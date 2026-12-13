package com.intellij.psi;

import com.intellij.lang.ASTNode;
import com.intellij.lang.LightTreeEdit;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolder;

public interface PsiElement extends UserDataHolder {
    <T> T getCopyableUserData(Key<T> key);
    <T> void putCopyableUserData(Key<T> key, T value);

    default com.intellij.lang.Language getLanguage() {
        return com.intellij.lang.Language.forFileName(getContainingFile().getName());
    }
    com.intellij.openapi.project.Project getProject();
    void delete();
    default PsiElement add(PsiElement element) { return addBefore(element, null); }
    default PsiElement addBefore(PsiElement element, PsiElement anchor) {
        return LightTreeEdit.insert(this, element, anchor, true);
    }
    default PsiElement addAfter(PsiElement element, PsiElement anchor) {
        return LightTreeEdit.insert(this, element, anchor, false);
    }
    default PsiElement replace(PsiElement element) {
        return LightTreeEdit.replace(this, java.util.Objects.requireNonNull(element));
    }
    String getText();
    TextRange getTextRange();
    int getTextLength();
    int getTextOffset();
    default PsiElement getNavigationElement() { return this; }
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
    default PsiElement getOriginalElement() { return this; }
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
