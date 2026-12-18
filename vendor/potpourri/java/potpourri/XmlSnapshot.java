package potpourri;

import com.intellij.lang.Language;
import com.intellij.lang.xml.XMLLanguage;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.XmlElementVisitor;
import com.intellij.psi.meta.PsiMetaData;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.xml.*;
import com.intellij.util.IncorrectOperationException;
import com.intellij.xml.XmlNSDescriptor;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import static com.intellij.psi.xml.XmlElementType.*;
import static com.intellij.psi.xml.XmlTokenType.*;

/** XML PSI views over one document revision. XML declarations and namespaces never open other files. */
public final class XmlSnapshot extends Snapshot implements XmlFile {
    private final Language xmlLanguage;
    private final FileViewProvider view;
    private final long viewStamp;
    private final Doc xmlDocument;

    XmlSnapshot(String name, String source, Language language) { this(name, source, language, null); }

    private XmlSnapshot(String name, String source, Language language, FileViewProvider view) {
        super(name, source, XML_FILE);
        this.xmlLanguage = language;
        this.view = view;
        if (view == null) viewStamp = -1;
        else {
            project = view.getManager().getProject();
            virtualFile = view.getVirtualFile();
            document = view.getDocument();
            viewStamp = view.getModificationStamp();
        }
        xmlDocument = new Doc(this, new XmlTreeParser(source).parse());
    }

    public static boolean supports(Language language) {
        for (var candidate = language; candidate != null; candidate = candidate.getBaseLanguage())
            if (candidate == XMLLanguage.INSTANCE) return true;
        return false;
    }

    public static XmlFile fromView(FileViewProvider view) {
        var language = view.getBaseLanguage();
        if (!supports(language)) throw new IllegalArgumentException("Expected an XML file view");
        return new XmlSnapshot(view.getVirtualFile().getName(), view.getContents().toString(), language, view);
    }

    @Override public Language getLanguage() { return xmlLanguage; }
    @Override public FileViewProvider getViewProvider() { return view == null ? super.getViewProvider() : view; }
    @Override public XmlDocument getDocument() { return xmlDocument; }
    @Override public XmlTag getRootTag() { return xmlDocument.getRootTag(); }
    @Override public void accept(PsiElementVisitor visitor) {
        if (visitor instanceof XmlElementVisitor xml) xml.visitXmlFile(this);
        else visitor.visitFile(this);
    }

    @Override public boolean isValid() {
        if (!super.isValid() || project != null && project.isDisposed()) return false;
        if (view == null) return true;
        if (!view.getVirtualFile().isValid()) return false;
        try {
            return view.getModificationStamp() == viewStamp && (document == null || document.getModificationStamp() == viewStamp);
        } catch (IllegalStateException stale) {
            return false;
        }
    }

    XmlSnapshot edit(int start, int end, String contents) {
        if (!isValid()) throw new IncorrectOperationException("The XML element is stale");
        if (project == null || document == null || !document.isWritable())
            throw new IncorrectOperationException("The XML document is read-only");
        var application = ApplicationManager.getApplication();
        application.assertIsDispatchThread();
        application.assertWriteAccessAllowed();
        var worker = WindowPool.currentWindowProject();
        if (worker != null && worker != project) throw new IncorrectOperationException("The XML document belongs to another worker");
        Objects.checkFromToIndex(start, end, source.length());
        if (source.length() - (end - start) + contents.length() > XmlTreeParser.MAX_TEXT)
            throw new IncorrectOperationException("The XML edit exceeds the document size limit");
        if (end - start == contents.length() && source.startsWith(contents, start)) return this;
        // Parse before editing so rejected structural limits cannot change the active document.
        new XmlTreeParser(source.substring(0, start) + contents + source.substring(end)).parse();
        var manager = PsiDocumentManager.getInstance(project);
        if (manager.getPsiFile(document) != this)
            throw new IncorrectOperationException("The XML document is not the current project revision");
        document.replaceString(start, end, contents);
        manager.commitDocument(document);
        if (manager.getPsiFile(document) instanceof XmlSnapshot current) return current;
        throw new IncorrectOperationException("The edited XML document could not be refreshed");
    }

    <T extends PsiElement> T elementStartingAt(int offset, Class<T> type) {
        for (PsiElement hit = findElementAt(offset); hit != null; hit = hit.getParent()) {
            if (type.isInstance(hit) && hit.getTextRange().getStartOffset() == offset) return type.cast(hit);
        }
        return null;
    }

    <T extends PsiElement> T containingElementAt(int offset, Class<T> type) {
        for (PsiElement hit = findElementAt(offset); hit != null; hit = hit.getParent())
            if (type.isInstance(hit)) return type.cast(hit);
        return null;
    }

    static String requireName(String name) {
        if (name == null || !XmlTreeParser.qName(name)) throw new IncorrectOperationException("Invalid XML name: " + name);
        return name;
    }

    static String prefix(String name) {
        int colon = name.indexOf(':');
        return colon < 0 ? "" : name.substring(0, colon);
    }

    static String localName(String name) { return name.substring(name.indexOf(':') + 1); }

    static class Node extends Element implements XmlElement {
        Node(Element parent, IElementType type, int start, int end) { super(parent, type, start, end); }

        final XmlSnapshot xmlFile() { return (XmlSnapshot) file; }
        final int start() { return getTextRange().getStartOffset(); }
        final int end() { return getTextRange().getEndOffset(); }
        @Override public boolean isValid() { return xmlFile().isValid(); }
        @Override public int getStartOffset() { return start(); }

        @Override public void delete() { xmlFile().edit(start(), end(), ""); }

        @Override public PsiElement replace(PsiElement replacement) {
            if (!(replacement instanceof XmlElement) || !replacement.isValid())
                throw new IncorrectOperationException("Replacement must be a live XML element");
            if ((this instanceof XmlTagChild) != (replacement instanceof XmlTagChild)
                    || (this instanceof XmlAttribute) != (replacement instanceof XmlAttribute))
                throw new IncorrectOperationException("The XML replacement belongs to a different syntactic role");
            var current = xmlFile().edit(start(), end(), replacement.getText());
            if (replacement instanceof XmlText) return current.containingElementAt(start(), XmlText.class);
            Class<? extends XmlElement> role = replacement instanceof XmlAttribute ? XmlAttribute.class
                    : replacement instanceof XmlTag ? XmlTag.class : XmlTagChild.class;
            return current.elementStartingAt(start(), role);
        }

        final void dispatch(PsiElementVisitor visitor, Consumer<XmlElementVisitor> callback) {
            if (visitor instanceof XmlElementVisitor xml) callback.accept(xml);
            else visitor.visitElement(this);
        }

        @Override public void accept(PsiElementVisitor visitor) { dispatch(visitor, xml -> xml.visitXmlElement(this)); }
    }

    static final class Token extends Node implements XmlToken {
        Token(Element parent, IElementType type, int from, int to) { super(parent, type, from, to); }
        @Override public IElementType getTokenType() { return getElementType(); }
        @Override public void accept(PsiElementVisitor visitor) { dispatch(visitor, xml -> xml.visitXmlToken(this)); }
    }

    static void token(Element parent, IElementType type, int from, int to) {
        if (to > from) new Token(parent, type, from, to);
    }

    static void contentTokens(Node parent, int from, int to, IElementType plain, boolean decodeReferences) {
        String source = parent.xmlFile().source;
        int offset = from;
        for (int i = from; decodeReferences && i < to; i++) {
            if (source.charAt(i) != '&') continue;
            int end = XmlCharacterData.entityEnd(source, i, to);
            if (end == i) continue;
            token(parent, plain, offset, i);
            String name = source.substring(i + 1, end - 1);
            token(parent, XmlCharacterData.decodeEntity(name) == null ? XML_ENTITY_REF_TOKEN : XML_CHAR_ENTITY_REF, i, end);
            offset = end;
            i = end - 1;
        }
        token(parent, plain, offset, to);
    }

    private static void materialize(Element parent, XmlTreeParser.Part part) {
        if (part instanceof XmlTreeParser.Tag tag) {
            new XmlSnapshotTag(parent, tag);
        } else if (part instanceof XmlTreeParser.Attribute attribute) {
            new XmlSnapshotAttribute(parent, attribute);
        } else {
            var raw = (XmlTreeParser.Raw) part;
            switch (raw.kind()) {
                case TEXT, CDATA -> new XmlSnapshotText(parent, raw);
                case COMMENT -> new Comment(parent, raw);
                case DOCTYPE -> new Doctype(parent, raw);
                case DECLARATION -> new Declaration(parent, raw);
                case INSTRUCTION -> new Instruction(parent, raw);
                case SPACE -> token(parent, TAG_WHITE_SPACE, raw.start(), raw.end());
                case ERROR -> token(parent, XML_BAD_CHARACTER, raw.start(), raw.end());
            }
        }
    }

    static void materialize(Element parent, List<XmlTreeParser.Part> parts) {
        for (var part : parts) materialize(parent, part);
    }

    private static final class Doc extends Node implements XmlDocument {
        private final Prolog prolog;
        private final XmlTag root;

        Doc(XmlSnapshot file, List<XmlTreeParser.Part> parts) {
            super(file, XML_DOCUMENT, 0, file.source.length());
            int firstTag = 0;
            while (firstTag < parts.size() && !(parts.get(firstTag) instanceof XmlTreeParser.Tag)) firstTag++;
            int prologEnd = firstTag == parts.size() ? file.source.length() : parts.get(firstTag).start();
            prolog = new Prolog(this, prologEnd, parts.subList(0, firstTag));
            materialize(this, parts.subList(firstTag, parts.size()));
            XmlTag found = null;
            for (var child : getChildren()) {
                if (child instanceof XmlTag tag) { found = tag; break; }
            }
            root = found;
        }

        @Override public XmlProlog getProlog() { return prolog; }
        @Override public XmlTag getRootTag() { return root; }
        @Override public XmlNSDescriptor getRootTagNSDescriptor() { return null; }
        @Override public XmlNSDescriptor getDefaultNSDescriptor(String namespace, boolean strict) { return null; }
        @Override public PsiMetaData getMetaData() { return null; }
        @Override public void accept(PsiElementVisitor visitor) { dispatch(visitor, xml -> xml.visitXmlDocument(this)); }
    }

    private static final class Prolog extends Node implements XmlProlog {
        Prolog(Element parent, int end, List<XmlTreeParser.Part> parts) {
            super(parent, XML_PROLOG, 0, end);
            materialize(this, parts);
        }

        @Override public XmlDoctype getDoctype() {
            for (var child : getChildren()) if (child instanceof XmlDoctype doctype) return doctype;
            return null;
        }
        @Override public void accept(PsiElementVisitor visitor) { dispatch(visitor, xml -> xml.visitXmlProlog(this)); }
    }

    private static final class Comment extends Node implements XmlComment {
        private final TextRange content;
        Comment(Element parent, XmlTreeParser.Raw raw) {
            super(parent, XML_COMMENT, raw.start(), raw.end());
            content = raw.content();
            token(this, XML_COMMENT_START, start(), content.getStartOffset());
            token(this, XML_COMMENT_CHARACTERS, content.getStartOffset(), content.getEndOffset());
            token(this, XML_COMMENT_END, content.getEndOffset(), end());
        }
        @Override public IElementType getTokenType() { return XML_COMMENT; }
        @Override public String getCommentText() { return content.substring(xmlFile().source); }
        @Override public void accept(PsiElementVisitor visitor) {
            if (visitor instanceof XmlElementVisitor xml) xml.visitXmlComment(this);
            else visitor.visitComment(this);
        }
    }

    private static final class Declaration extends Node implements XmlDecl {
        Declaration(Element parent, XmlTreeParser.Raw raw) {
            super(parent, XML_DECL, raw.start(), raw.end());
            token(this, XML_DECL_START, start(), raw.name().getEndOffset());
            token(this, XML_TAG_CHARACTERS, raw.name().getEndOffset(), raw.content().getEndOffset());
            token(this, XML_DECL_END, raw.content().getEndOffset(), end());
        }
        @Override public void accept(PsiElementVisitor visitor) { dispatch(visitor, xml -> xml.visitXmlDecl(this)); }
    }

    private static final class Instruction extends Node implements XmlProcessingInstruction {
        Instruction(Element parent, XmlTreeParser.Raw raw) {
            super(parent, XML_PROCESSING_INSTRUCTION, raw.start(), raw.end());
            token(this, XML_PI_START, start(), raw.content().getStartOffset());
            token(this, XML_PI_TARGET, raw.name().getStartOffset(), raw.name().getEndOffset());
            token(this, XML_TAG_CHARACTERS, raw.name().getEndOffset(), raw.content().getEndOffset());
            token(this, XML_PI_END, raw.content().getEndOffset(), end());
        }
        @Override public void accept(PsiElementVisitor visitor) { dispatch(visitor, xml -> xml.visitXmlProcessingInstruction(this)); }
    }

    private static final class Doctype extends Node implements XmlDoctype {
        private final XmlElement name;
        private final String publicId;
        private final String systemId;
        private final PsiElement systemElement;
        private final XmlMarkupDecl declaration;

        Doctype(Element parent, XmlTreeParser.Raw raw) {
            super(parent, XML_DOCTYPE, raw.start(), raw.end());
            String source = xmlFile().source;
            token(this, XML_DOCTYPE_START, start(), start() + 9);
            token(this, TAG_WHITE_SPACE, start() + 9, raw.name().getStartOffset());
            name = raw.name().isEmpty() ? null : new Token(this, XML_NAME, raw.name().getStartOffset(), raw.name().getEndOffset());
            int offset = raw.name().getEndOffset();
            int marker = nextNonSpace(offset);
            token(this, TAG_WHITE_SPACE, offset, marker);
            boolean publicMarker = source.startsWith("PUBLIC", marker);
            if (publicMarker || source.startsWith("SYSTEM", marker)) {
                token(this, publicMarker ? XML_DOCTYPE_PUBLIC : XML_DOCTYPE_SYSTEM, marker, marker + 6);
                offset = marker + 6;
            } else offset = marker;

            TextRange publicRange = publicMarker ? quotedAt(nextNonSpace(offset)) : null;
            if (publicRange != null) {
                token(this, TAG_WHITE_SPACE, offset, publicRange.getStartOffset());
                token(this, XML_ATTRIBUTE_VALUE_TOKEN, publicRange.getStartOffset(), publicRange.getEndOffset());
                offset = publicRange.getEndOffset();
            }
            publicId = publicRange == null ? null : unquote(publicRange, source);

            TextRange systemRange = publicMarker || source.startsWith("SYSTEM", marker) ? quotedAt(nextNonSpace(offset)) : null;
            if (systemRange == null) {
                systemElement = null;
                systemId = null;
            } else {
                token(this, TAG_WHITE_SPACE, offset, systemRange.getStartOffset());
                systemElement = new Token(this, XML_ATTRIBUTE_VALUE_TOKEN, systemRange.getStartOffset(), systemRange.getEndOffset());
                systemId = unquote(systemRange, source);
                offset = systemRange.getEndOffset();
            }
            int subset = nextNonSpace(offset);
            token(this, TAG_WHITE_SPACE, offset, subset);
            int close = end() > start() && source.charAt(end() - 1) == '>' ? end() - 1 : end();
            if (subset < close && source.charAt(subset) == '[') {
                declaration = new Markup(this, subset, close);
            } else {
                declaration = null;
                token(this, XML_TAG_CHARACTERS, subset, close);
            }
            token(this, XML_DOCTYPE_END, close, end());
        }

        private int nextNonSpace(int start) {
            while (start < end() && XmlTreeParser.whitespace(xmlFile().source.charAt(start))) start++;
            return start;
        }

        private TextRange quotedAt(int start) {
            if (start >= end()) return null;
            String source = xmlFile().source;
            char quote = source.charAt(start);
            if (quote != '"' && quote != '\'') return null;
            int closing = source.indexOf(quote, start + 1);
            return closing < 0 || closing >= end() ? null : new TextRange(start, closing + 1);
        }

        private static String unquote(TextRange range, String source) {
            return source.substring(range.getStartOffset() + 1, range.getEndOffset() - 1);
        }

        @Override public XmlElement getNameElement() { return name; }
        @Override public String getDtdUri() { return systemId; }
        @Override public PsiElement getDtdUrlElement() { return systemElement; }
        @Override public XmlMarkupDecl getMarkupDecl() { return declaration; }
        @Override public String getPublicId() { return publicId; }
        @Override public String getSystemId() { return systemId; }
        @Override public void accept(PsiElementVisitor visitor) { dispatch(visitor, xml -> xml.visitXmlDoctype(this)); }
    }

    private static final class Markup extends Node implements XmlMarkupDecl {
        Markup(Element parent, int from, int to) { super(parent, XML_MARKUP_DECL, from, to); }
        @Override public PsiMetaData getMetaData() { return null; }
    }
}
