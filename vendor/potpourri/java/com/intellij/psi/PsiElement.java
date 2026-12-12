package com.intellij.psi;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolder;

public interface PsiElement extends UserDataHolder {
    default com.intellij.lang.Language getLanguage() {
        return com.intellij.lang.Language.forFileName(getContainingFile().getName());
    }
    com.intellij.openapi.project.Project getProject();
    void delete();
    String getText();
    TextRange getTextRange();
    int getTextLength();
    int getTextOffset();
    PsiElement getParent();
    PsiElement[] getChildren();
    default void accept(PsiElementVisitor visitor) {
        if (this instanceof PsiFile file) visitor.visitFile(file);
        else if (this instanceof PsiComment comment) visitor.visitComment(comment);
        else if (this instanceof PsiErrorElement error) visitor.visitErrorElement(error);
        else if (this instanceof PsiDirectory directory) visitor.visitDirectory(directory);
        else visitor.visitElement(this);
    }
    default void acceptChildren(PsiElementVisitor visitor) {
        for (PsiElement child : getChildren()) child.accept(visitor);
    }
    PsiElement getFirstChild();
    PsiElement getLastChild();
    PsiElement getNextSibling();
    PsiElement getPrevSibling();
    PsiElement findElementAt(int relativeOffset);
    PsiFile getContainingFile();
    ASTNode getNode();
    default PsiReference[] getReferences() { return PsiReference.EMPTY_ARRAY; }
    default boolean isValid() { return true; }
    default boolean isPhysical() {
        var file = getContainingFile();
        return file != null && file != this && file.isPhysical();
    }
    default boolean isWritable() { return false; }
    default boolean textMatches(CharSequence text) { return getText().contentEquals(text); }
}
