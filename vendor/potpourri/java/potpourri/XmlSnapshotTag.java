package potpourri;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.XmlElementFactory;
import com.intellij.psi.meta.PsiMetaData;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlTagChild;
import com.intellij.psi.xml.XmlTagValue;
import com.intellij.psi.xml.XmlText;
import com.intellij.util.IncorrectOperationException;
import com.intellij.xml.XmlElementDescriptor;
import com.intellij.xml.XmlNSDescriptor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;

import static com.intellij.psi.xml.XmlElementType.XML_TAG;
import static com.intellij.psi.xml.XmlTokenType.*;

final class XmlSnapshotTag extends XmlSnapshot.Node implements XmlTag {
    static final String XML_NAMESPACE = "http://www.w3.org/XML/1998/namespace";
    static final String XMLNS_NAMESPACE = "http://www.w3.org/2000/xmlns/";

    private final XmlTreeParser.Tag tag;
    private final String name;
    private final XmlAttribute[] attributes;
    private final XmlTagChild[] body;
    private final XmlTagValue value = new TagValue();

    XmlSnapshotTag(Element parent, XmlTreeParser.Tag tag) {
        super(parent, XML_TAG, tag.start(), tag.end());
        this.tag = tag;
        name = tag.name().substring(xmlFile().source);
        XmlSnapshot.token(this, XML_START_TAG_START, start(), start() + 1);
        XmlSnapshot.token(this, XML_NAME, tag.name().getStartOffset(), tag.name().getEndOffset());
        XmlSnapshot.materialize(this, tag.header());
        if (tag.startDelimiter() != null)
            XmlSnapshot.token(this, tag.selfClosing() ? XML_EMPTY_ELEMENT_END : XML_TAG_END,
                    tag.startDelimiter().getStartOffset(), tag.startDelimiter().getEndOffset());
        XmlSnapshot.materialize(this, tag.body());
        var close = tag.closing();
        if (close != null) {
            XmlSnapshot.token(this, XML_END_TAG_START, close.start(), close.start() + 2);
            XmlSnapshot.token(this, XML_NAME, close.name().getStartOffset(), close.name().getEndOffset());
            if (close.delimiter() != null) {
                XmlSnapshot.token(this, TAG_WHITE_SPACE, close.name().getEndOffset(), close.delimiter().getStartOffset());
                XmlSnapshot.token(this, XML_TAG_END, close.delimiter().getStartOffset(), close.delimiter().getEndOffset());
            }
        }
        var attrs = new ArrayList<XmlAttribute>();
        var nodes = new ArrayList<XmlTagChild>();
        for (var child : getChildren()) {
            if (child instanceof XmlAttribute attribute) attrs.add(attribute);
            if (child instanceof XmlTagChild node) nodes.add(node);
        }
        attributes = attrs.toArray(XmlAttribute[]::new);
        body = nodes.toArray(XmlTagChild[]::new);
    }

    @Override public String getName() { return name; }
    @Override public String getLocalName() { return XmlSnapshot.localName(name); }
    @Override public String getNamespacePrefix() { return XmlSnapshot.prefix(name); }
    @Override public String getNamespace() { return getNamespaceByPrefix(getNamespacePrefix()); }
    @Override public XmlElementDescriptor getDescriptor() { return null; }
    @Override public XmlNSDescriptor getNSDescriptor(String namespace, boolean strict) { return null; }
    @Override public PsiMetaData getMetaData() { return null; }
    @Override public XmlAttribute[] getAttributes() { return attributes.clone(); }
    @Override public XmlTagValue getValue() { return value; }
    @Override public boolean isEmpty() { return tag.closing() == null; }
    @Override public int getTextOffset() { return tag.name().getStartOffset(); }

    @Override public XmlAttribute getAttribute(String name) {
        for (var attribute : attributes) if (attribute.getName().equals(name)) return attribute;
        return null;
    }

    @Override public XmlAttribute getAttribute(String name, String namespace) {
        if (namespace == null) return getAttribute(name);
        for (var attribute : attributes) {
            if (attribute.getLocalName().equals(name) && attribute.getNamespace().equals(namespace)) return attribute;
        }
        return null;
    }

    @Override public String getAttributeValue(String name) { return getAttributeValue(name, null); }
    @Override public String getAttributeValue(String name, String namespace) {
        var attribute = getAttribute(name, namespace);
        return attribute == null ? null : attribute.getValue();
    }

    @Override public boolean hasNamespaceDeclarations() {
        for (var attribute : attributes) if (attribute.isNamespaceDeclaration()) return true;
        return false;
    }

    @Override public Map<String, String> getLocalNamespaceDeclarations() {
        var declarations = new LinkedHashMap<String, String>();
        for (var attribute : attributes) {
            if (!attribute.isNamespaceDeclaration() || attribute.getValueElement() == null) continue;
            String prefix = attribute.getName().equals("xmlns") ? "" : attribute.getLocalName();
            if (!prefix.equals("xml") && !prefix.equals("xmlns")) declarations.putIfAbsent(prefix, attribute.getDisplayValue());
        }
        return Collections.unmodifiableMap(declarations);
    }

    @Override public String getNamespaceByPrefix(String prefix) {
        Objects.requireNonNull(prefix);
        if (prefix.equals("xml")) return XML_NAMESPACE;
        if (prefix.equals("xmlns")) return XMLNS_NAMESPACE;
        for (XmlTag scope = this; scope != null; scope = scope.getParentTag()) {
            var declared = scope.getLocalNamespaceDeclarations().get(prefix);
            if (declared != null) return declared;
        }
        return "";
    }

    private Map<String, String> visibleNamespaces() {
        var namespaces = new LinkedHashMap<String, String>();
        namespaces.put("xml", XML_NAMESPACE);
        namespaces.put("xmlns", XMLNS_NAMESPACE);
        for (XmlTag scope = this; scope != null; scope = scope.getParentTag())
            scope.getLocalNamespaceDeclarations().forEach(namespaces::putIfAbsent);
        namespaces.putIfAbsent("", "");
        return namespaces;
    }

    @Override public String getPrefixByNamespace(String namespace) {
        for (var entry : visibleNamespaces().entrySet()) if (entry.getValue().equals(namespace)) return entry.getKey();
        return null;
    }

    @Override public String[] knownNamespaces() { return new LinkedHashSet<>(visibleNamespaces().values()).toArray(String[]::new); }

    @Override public XmlTag[] getSubTags() {
        var result = new ArrayList<XmlTag>();
        for (var child : body) if (child instanceof XmlTag subTag) result.add(subTag);
        return result.toArray(XmlTag[]::new);
    }

    @Override public XmlTag[] findSubTags(String name) { return findSubTags(name, null); }

    @Override public XmlTag[] findSubTags(String name, String namespace) {
        var result = new ArrayList<XmlTag>();
        for (var child : body)
            if (child instanceof XmlTag subTag && matches(subTag, name, namespace)) result.add(subTag);
        return result.toArray(XmlTag[]::new);
    }

    @Override public XmlTag findFirstSubTag(String name) {
        for (var child : body)
            if (child instanceof XmlTag subTag && matches(subTag, name, null)) return subTag;
        return null;
    }

    private static boolean matches(XmlTag child, String name, String namespace) {
        if (namespace == null) return child.getName().equals(name);
        return child.getLocalName().equals(name) && child.getNamespace().equals(namespace);
    }

    @Override public String getSubTagText(String name) {
        var child = findFirstSubTag(name);
        return child == null ? null : child.getValue().getText();
    }

    @Override public XmlAttribute setAttribute(String name, String text) { return setAttribute(name, null, text); }

    @Override public XmlAttribute setAttribute(String name, String namespace, String text) {
        XmlSnapshot.requireName(name);
        var existing = (XmlSnapshotAttribute) getAttribute(name, namespace);
        if (existing != null) {
            if (text == null) { existing.delete(); return null; }
            return existing.replaceValue(text);
        }
        if (text == null) return null;
        String qualifiedName = name;
        String declaration = "";
        if (namespace != null && !namespace.isEmpty()) {
            String prefix = null;
            for (var entry : visibleNamespaces().entrySet()) {
                if (!entry.getKey().isEmpty() && entry.getValue().equals(namespace)) {
                    prefix = entry.getKey();
                    break;
                }
            }
            if (prefix == null) {
                var inScope = visibleNamespaces();
                String preferred = XmlSnapshot.prefix(name);
                prefix = !preferred.isEmpty() && !inScope.containsKey(preferred) ? preferred : "ns";
                for (int i = 1; inScope.containsKey(prefix); i++) prefix = "ns" + i;
                declaration = " xmlns:" + prefix + "=\"" + XmlCharacterData.escape(namespace, '"') + "\"";
            }
            qualifiedName = prefix + ":" + XmlSnapshot.localName(name);
        }
        String attribute = declaration + " " + qualifiedName + "=\"" + XmlCharacterData.escape(text, '"') + "\"";
        var current = xmlFile().edit(mutationDelimiter(), mutationDelimiter(), attribute);
        var refreshed = current.elementStartingAt(start(), XmlTag.class);
        return refreshed == null ? null : refreshed.getAttribute(qualifiedName);
    }

    @Override public XmlTag createChildTag(String localName, String namespace, String body, boolean enforceNamespacesDeep) {
        XmlSnapshot.requireName(localName);
        String qualifier = XmlSnapshot.prefix(localName);
        if (namespace != null && qualifier.isEmpty() && !getNamespaceByPrefix("").equals(namespace)) {
            var inherited = getPrefixByNamespace(namespace);
            if (inherited != null) qualifier = inherited;
        }
        String qualified = qualifier.isEmpty() ? localName : qualifier + ":" + XmlSnapshot.localName(localName);
        var source = new StringBuilder("<").append(qualified);
        if (namespace != null) {
            if (qualifier.isEmpty())
                source.append(" xmlns=\"").append(XmlCharacterData.escape(namespace, '"')).append('"');
            else if (!qualifier.equals("xml") && !qualifier.equals("xmlns"))
                source.append(" xmlns:").append(qualifier).append("=\"").append(XmlCharacterData.escape(namespace, '"')).append('"');
            if (enforceNamespacesDeep && !qualifier.isEmpty())
                source.append(" xmlns=\"").append(XmlCharacterData.escape(namespace, '"')).append('"');
        }
        if (body == null) source.append("/>");
        else source.append('>').append(body).append("</").append(qualified).append('>');
        return XmlElementFactory.getInstance(getProject()).createTagFromText(source, getLanguage());
    }

    @Override public XmlTag addSubTag(XmlTag child, boolean first) {
        if (!child.isValid()) throw new IncorrectOperationException("Cannot insert a stale XML tag");
        int offset = first ? contentStart() : contentEnd();
        var result = insertBody(child.getText(), offset);
        return result.file.elementStartingAt(result.start, XmlTag.class);
    }

    @Override public XmlTag setName(String name) {
        XmlSnapshot.requireName(name);
        var closing = tag.closing();
        int from = tag.name().getStartOffset();
        int to = tag.name().getEndOffset();
        String replacement = name;
        if (closing != null) {
            replacement = name + xmlFile().source.substring(to, closing.name().getStartOffset()) + name;
            to = closing.name().getEndOffset();
        }
        return xmlFile().edit(from, to, replacement).elementStartingAt(start(), XmlTag.class);
    }

    @Override public void collapseIfEmpty() {
        if (tag.closing() != null && body.length == 0) xmlFile().edit(mutationDelimiter(), end(), "/>");
    }

    @Override public PsiElement add(PsiElement element) { return addBefore(element, null); }
    @Override public PsiElement addBefore(PsiElement element, PsiElement anchor) { return insert(element, anchor, true); }
    @Override public PsiElement addAfter(PsiElement element, PsiElement anchor) { return insert(element, anchor, false); }

    private PsiElement insert(PsiElement element, PsiElement anchor, boolean before) {
        Objects.requireNonNull(element);
        if (!element.isValid()) throw new IncorrectOperationException("Cannot insert a stale XML element");
        if (anchor != null && anchor.getParent() != this) throw new IncorrectOperationException("The anchor is not a child of this tag");
        if (element instanceof XmlAttribute attribute) {
            if (anchor != null && !(anchor instanceof XmlAttribute)) throw new IncorrectOperationException("Expected an XML attribute anchor");
            int offset = anchor == null ? mutationDelimiter()
                    : before ? anchor.getTextRange().getStartOffset() : anchor.getTextRange().getEndOffset();
            String insertion = before && anchor != null ? attribute.getText() + " " : " " + attribute.getText();
            int target = before && anchor != null ? offset : offset + 1;
            return xmlFile().edit(offset, offset, insertion).elementStartingAt(target, XmlAttribute.class);
        }
        if (!(element instanceof XmlTagChild)) throw new IncorrectOperationException("Expected an XML tag child");
        if (anchor != null && !(anchor instanceof XmlTagChild)) throw new IncorrectOperationException("Expected an XML body anchor");
        int offset = anchor == null ? before ? contentEnd() : contentStart()
                : before ? anchor.getTextRange().getStartOffset() : anchor.getTextRange().getEndOffset();
        var result = insertBody(element.getText(), offset);
        if (element instanceof XmlText) return result.file.containingElementAt(result.start, XmlText.class);
        return result.file.elementStartingAt(result.start, XmlTagChild.class);
    }

    @Override public void deleteChildRange(PsiElement first, PsiElement last) {
        if (first.getParent() != this || last.getParent() != this
                || (first instanceof XmlAttribute) != (last instanceof XmlAttribute)
                || (first instanceof XmlTagChild) != (last instanceof XmlTagChild)
                || !(first instanceof XmlAttribute || first instanceof XmlTagChild))
            throw new IncorrectOperationException("Expected XML children of the same role");
        xmlFile().edit(first.getTextRange().getStartOffset(), last.getTextRange().getEndOffset(), "");
    }

    @Override public void accept(PsiElementVisitor visitor) { dispatch(visitor, xml -> xml.visitXmlTag(this)); }

    private int mutationDelimiter() {
        if (tag.startDelimiter() == null) throw new IncorrectOperationException("The XML start tag is incomplete");
        return tag.startDelimiter().getStartOffset();
    }

    private int contentStart() {
        return tag.startDelimiter() != null ? tag.startDelimiter().getEndOffset() : end();
    }

    private int contentEnd() { return tag.closing() == null ? end() : tag.closing().start(); }

    private Inserted insertBody(String text, int offset) {
        if (tag.selfClosing()) {
            int delimiter = mutationDelimiter();
            return new Inserted(xmlFile().edit(delimiter, end(), ">" + text + "</" + name + ">"), delimiter + 1);
        }
        if (tag.startDelimiter() == null) throw new IncorrectOperationException("The XML start tag is incomplete");
        return new Inserted(xmlFile().edit(offset, offset, text), offset);
    }

    private record Inserted(XmlSnapshot file, int start) {}

    private final class TagValue implements XmlTagValue {
        @Override public XmlTagChild[] getChildren() { return body.clone(); }
        @Override public XmlText[] getTextElements() {
            var result = new ArrayList<XmlText>();
            for (var child : body) if (child instanceof XmlText text) result.add(text);
            return result.toArray(XmlText[]::new);
        }
        @Override public TextRange getTextRange() { return new TextRange(contentStart(), contentEnd()); }
        @Override public String getText() { return getTextRange().substring(xmlFile().source); }
        @Override public String getTrimmedText() {
            var text = new StringBuilder();
            for (var element : getTextElements()) text.append(element.getValue());
            return text.toString().trim();
        }
        @Override public boolean hasCDATA() {
            for (var child : body) if (child instanceof XmlSnapshotText text && text.isCdata()) return true;
            return false;
        }
        @Override public void setText(String text) {
            setEscapedText(text == null ? "" : XmlCharacterData.escape(text, '\0'));
        }
        @Override public void setEscapedText(String text) {
            String replacement = text == null ? "" : text;
            if (tag.selfClosing()) {
                if (!replacement.isEmpty()) insertBody(replacement, contentStart());
            } else {
                if (tag.startDelimiter() == null) throw new IncorrectOperationException("The XML start tag is incomplete");
                xmlFile().edit(contentStart(), contentEnd(), replacement);
            }
        }
    }
}
