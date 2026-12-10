package potpourri;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.psi.*;
import com.intellij.psi.tree.IElementType;
import java.io.*;
import java.util.*;

class Snapshot extends Element implements PsiFile {
    final String name, source;
    com.intellij.openapi.editor.Document document;
    com.intellij.openapi.project.Project project;
    boolean valid = true;
    com.intellij.openapi.vfs.VirtualFile virtualFile;
    @Override public com.intellij.openapi.vfs.VirtualFile getVirtualFile() { return virtualFile; }

    Snapshot(String name, String source) {
        super(null, "file", 0, source.length());
        this.name = name;
        this.source = source;
        file = this;
    }

    @Override public String getName() { return name; }

    static Snapshot create(String name, String source) {
        return com.intellij.lang.Language.forFileName(name) == org.jetbrains.yaml.YAMLLanguage.INSTANCE
                ? new YamlSnapshot(name, source) : new Snapshot(name, source);
    }

    Element child(Element parent, String kind, int start, int end) {
        return new Element(parent, kind, start, end);
    }

    static Snapshot read(DataInputStream in) throws IOException {
        Snapshot file = create(Bridge.string(in), Bridge.string(in));
        int count = in.readInt();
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

class Element extends UserDataHolderBase implements PsiElement, ASTNode {
    Snapshot file;
    private final Element parent;
    private final TextRange range;
    private final IElementType type;
    private final List<Element> children = new ArrayList<>(0);
    private final int index;

    Element(Element parent, String kind, int start, int end) {
        this.parent = parent;
        this.range = new TextRange(start, end);
        this.type = new IElementType(kind);
        this.index = parent == null ? 0 : parent.children.size();
        if (parent != null) {
            file = parent.file;
            parent.children.add(this);
        }
    }

    public com.intellij.openapi.project.Project getProject() { return file.project; }
    public boolean isValid() { return file.valid; }
    public boolean isWritable() { return isValid() && file.document != null && file.document.isWritable(); }
    public void delete() {
        if (parent == null) throw new UnsupportedOperationException("File deletion is unavailable");
        if (!isValid()) throw new IllegalStateException("The syntax snapshot is stale");
        if (!isWritable()) throw new UnsupportedOperationException("The syntax snapshot is read-only");
        file.document.deleteString(range.getStartOffset(), range.getEndOffset());
    }
    public PsiFile getContainingFile() { return file; }
    public PsiElement getParent() { return parent; }
    public PsiElement[] getChildren() { return children.toArray(PsiElement[]::new); }
    public PsiElement getFirstChild() { return children.isEmpty() ? null : children.get(0); }
    public PsiElement getLastChild() { return children.isEmpty() ? null : children.get(children.size() - 1); }
    public PsiElement getPrevSibling() { return index == 0 ? null : parent.children.get(index - 1); }
    public PsiElement getNextSibling() {
        return parent == null || index + 1 >= parent.children.size() ? null : parent.children.get(index + 1);
    }
    public String getText() { return range.substring(file.source); }
    public TextRange getTextRange() { return range; }
    public int getTextOffset() { return range.getStartOffset(); }
    public int getTextLength() { return range.getLength(); }
    public ASTNode getNode() { return this; }
    public PsiElement getPsi() { return this; }
    public IElementType getElementType() { return type; }
    public int getStartOffset() { return getTextOffset(); }

    public PsiElement findElementAt(int offset) {
        if (offset < 0 || offset >= getTextLength()) return null;
        int absolute = getTextOffset() + offset;
        Element current = this;
        search: while (!current.children.isEmpty()) {
            for (Element child : current.children) {
                if (child.range.containsOffset(absolute)) {
                    current = child;
                    continue search;
                }
            }
            return null;
        }
        return current;
    }
}
