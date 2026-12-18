package potpourri;

import com.intellij.lang.FileASTNode;
import com.intellij.lang.Language;
import com.intellij.lang.LighterAST;
import com.intellij.lang.TreeBackedLighterAST;
import com.intellij.psi.impl.source.CharTableImpl;
import com.intellij.psi.tree.IFileElementType;
import com.intellij.util.CharTable;
import com.intellij.psi.*;
import java.io.*;
import java.util.*;

class Snapshot extends Element implements PsiFile, FileASTNode {
    final String name, source;
    private Language language;
    private final CharTable charTable = new CharTableImpl();
    com.intellij.openapi.editor.Document document;
    com.intellij.openapi.project.Project project;
    boolean valid = true;
    boolean diskBacked;
    com.intellij.openapi.vfs.VirtualFile virtualFile;
    @Override public com.intellij.openapi.vfs.VirtualFile getVirtualFile() { return virtualFile; }

    Snapshot(String name, String source) {
        this(name, source, new IFileElementType("file", Language.forFileName(name), false));
    }

    Snapshot(String name, String source, IFileElementType type) {
        super(null, type, 0, source.length());
        this.name = name;
        this.source = source;
        file = this;
    }

    @Override public String getName() { return name; }
    @Override public PsiDirectory getParent() { return getContainingDirectory(); }
    @Override public FileASTNode getNode() { return this; }
    @Override public CharTable getCharTable() { return charTable; }
    @Override public boolean isParsed() { return true; }
    @Override public LighterAST getLighterAST() { return new TreeBackedLighterAST(this); }
    @Override public Language getLanguage() {
        return language == null ? Language.forFileName(name) : language;
    }

    static Snapshot create(String name, String source) {
        return create(name, source, Language.forFileName(name));
    }

    static Snapshot create(String name, String source, Language language) {
        if (XmlSnapshot.supports(language)) return new XmlSnapshot(name, source, language);
        Language base = language;
        while (base != null && base != org.jetbrains.yaml.YAMLLanguage.INSTANCE) base = base.getBaseLanguage();
        Snapshot snapshot = base == null ? new Snapshot(name, source) : new YamlSnapshot(name, source);
        snapshot.language = language;
        return snapshot;
    }

    Element child(Element parent, String kind, int start, int end) {
        return new Element(parent, kind, start, end);
    }

    static Snapshot read(DataInputStream in) throws IOException {
        Snapshot file = create(Bridge.string(in), Bridge.string(in));
        int count = in.readInt();
        if (file instanceof XmlSnapshot) {
            // Validate and consume the host ranges, keeping the XML tree produced from the source.
            var ranges = new ArrayList<com.intellij.openapi.util.TextRange>();
            ranges.add(file.getTextRange());
            for (int i = 0; i < count; i++) {
                var parent = ranges.get(in.readInt());
                int start = in.readInt(), end = in.readInt();
                if (start > end || !parent.containsRange(start, end)) throw new IOException("Syntax range outside parent");
                Bridge.string(in);
                ranges.add(new com.intellij.openapi.util.TextRange(start, end));
            }
            return file;
        }
        List<Element> nodes = new ArrayList<>();
        nodes.add(file);
        for (int i = 0; i < count; i++) {
            Element parent = nodes.get(in.readInt());
            int start = in.readInt(), end = in.readInt();
            if (start < parent.getTextOffset() || end > parent.getTextRange().getEndOffset())
                throw new IOException("Syntax range outside parent");
            nodes.add(file.child(parent, Bridge.string(in), start, end));
        }
        return file;
    }
}
