package potpourri;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import java.util.ArrayList;
import java.util.List;

public class Element extends UserDataHolderBase implements PsiElement, ASTNode {
    Snapshot file;
    private final Element parent;
    private final TextRange range;
    private final IElementType type;
    private final List<Element> children = new ArrayList<>(0);
    private final int index;

    Element(Element parent, String kind, int start, int end) {
        this(parent, new IElementType(kind), start, end);
    }

    protected Element(Element parent, IElementType type, int start, int end) {
        this.parent = parent;
        this.range = new TextRange(start, end);
        this.type = type;
        this.index = parent == null ? 0 : parent.children.size();
        if (parent != null) {
            file = parent.file;
            parent.children.add(this);
        }
    }

    public com.intellij.openapi.project.Project getProject() { return file.project; }
    public boolean isValid() {
        return file.valid && (!file.diskBacked || (!file.project.isDisposed() && file.virtualFile.isValid()));
    }
    public boolean isWritable() { return isValid() && file.document != null && file.document.isWritable(); }
    public void delete() {
        if (parent == null) throw new UnsupportedOperationException("File deletion is unavailable");
        if (!isValid()) throw new IllegalStateException("The syntax snapshot is stale");
        if (!isWritable()) throw new UnsupportedOperationException("The syntax snapshot is read-only");
        file.document.deleteString(range.getStartOffset(), range.getEndOffset());
    }
    public PsiFile getContainingFile() { return file; }
    public PsiElement getParent() { return parent; }
    @Override public int getStartOffsetInParent() { return ASTNode.super.getStartOffsetInParent(); }
    @Override public ASTNode getTreeParent() { return parent; }
    @Override public ASTNode getFirstChildNode() { return children.isEmpty() ? null : children.get(0); }
    @Override public ASTNode getLastChildNode() { return children.isEmpty() ? null : children.get(children.size() - 1); }
    @Override public ASTNode getTreeNext() { return (ASTNode) getNextSibling(); }
    @Override public ASTNode getTreePrev() { return (ASTNode) getPrevSibling(); }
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
        int absolute = getTextRange().getStartOffset() + offset;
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
