package com.intellij.extapi.psi;

import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;
import java.util.ArrayList;

/** Navigation over a parse revision or the current write action's private tree. */
public abstract class ASTDelegatePsiElement extends UserDataHolderBase implements PsiElement {
    private static PsiElement psi(ASTNode node) { return node == null ? null : node.getPsi(); }

    @Override public Project getProject() {
        var file = getContainingFile();
        if (file == null) throw new IllegalStateException("Detached syntax tree has no project");
        return file.getProject();
    }

    @Override public Language getLanguage() { return getNode().getElementType().getLanguage(); }
    @Override public String getText() { return getNode().getText(); }
    @Override public TextRange getTextRange() { return getNode().getTextRange(); }
    @Override public int getTextLength() { return getNode().getTextLength(); }
    @Override public int getTextOffset() { return getNode().getStartOffset(); }
    @Override public PsiElement getParent() { return psi(getNode().getTreeParent()); }
    @Override public PsiElement getFirstChild() { return psi(getNode().getFirstChildNode()); }
    @Override public PsiElement getLastChild() { return psi(getNode().getLastChildNode()); }
    @Override public PsiElement getNextSibling() { return psi(getNode().getTreeNext()); }
    @Override public PsiElement getPrevSibling() { return psi(getNode().getTreePrev()); }

    @Override public PsiElement[] getChildren() {
        var children = new ArrayList<PsiElement>();
        for (var node = getNode().getFirstChildNode(); node != null; node = node.getTreeNext()) {
            children.add(node.getPsi());
        }
        return children.toArray(PsiElement[]::new);
    }

    @Override public PsiFile getContainingFile() {
        var root = getNode();
        while (root.getTreeParent() != null) root = root.getTreeParent();
        return root.getPsi() instanceof PsiFile file ? file : null;
    }

    @Override public boolean isValid() {
        var file = getContainingFile();
        return file != null && file.isValid();
    }

    @Override public PsiElement findElementAt(int relativeOffset) {
        if (relativeOffset < 0 || relativeOffset >= getTextLength()) return null;
        int offset = getTextOffset() + relativeOffset;
        ASTNode node = getNode();
        while (node.getFirstChildNode() != null) {
            var child = node.getFirstChildNode();
            while (child != null && !child.getTextRange().containsOffset(offset)) child = child.getTreeNext();
            if (child == null) return null;
            node = child;
        }
        return node.getPsi();
    }

    @SuppressWarnings("unchecked")
    protected <T extends PsiElement> T findChildByType(IElementType type) {
        return (T) psi(getNode().findChildByType(type));
    }

    @SuppressWarnings("unchecked")
    protected <T extends PsiElement> T findChildByType(TokenSet types) {
        return (T) psi(getNode().findChildByType(types));
    }

    protected <T> T findChildByClass(Class<T> type) {
        for (var child = getFirstChild(); child != null; child = child.getNextSibling()) {
            if (type.isInstance(child)) return type.cast(child);
        }
        return null;
    }

    protected <T> T findNotNullChildByClass(Class<T> type) {
        T child = findChildByClass(type);
        if (child == null) throw new IllegalStateException("Missing direct PSI child of type " + type.getName());
        return child;
    }

    @Override public void accept(PsiElementVisitor visitor) { PsiElement.super.accept(visitor); }
    @Override public boolean isWritable() {
        return isValid() && com.intellij.psi.PsiDocumentManager.writableLightDocument(getContainingFile()) != null;
    }
    @Override public void delete() { com.intellij.lang.LightTreeEdit.replace(this, null); }
}
