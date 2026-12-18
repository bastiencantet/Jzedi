package com.intellij.psi;

import com.intellij.lang.ASTNode;
import com.intellij.lang.LightTreeEdit;
import com.intellij.openapi.util.Iconable;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolder;

public interface PsiElement extends UserDataHolder, Iconable {
    PsiElement[] EMPTY_ARRAY = new PsiElement[0];
    com.intellij.util.ArrayFactory<PsiElement> ARRAY_FACTORY = PsiElement[]::new;

    <T> T getCopyableUserData(Key<T> key);
    <T> void putCopyableUserData(Key<T> key, T value);

    default com.intellij.lang.Language getLanguage() {
        var file = getContainingFile();
        if (file == null) return com.intellij.lang.Language.ANY;
        return file == this ? com.intellij.lang.Language.forFileName(file.getName()) : file.getLanguage();
    }
    com.intellij.openapi.project.Project getProject();
    default PsiManager getManager() {
        var project = getProject();
        return project == null || project.isDisposed() ? null : PsiManager.getInstance(project);
    }
    @Override default javax.swing.Icon getIcon(int flags) { return com.intellij.ide.IconProvider.findIcon(this, flags); }

    /** Hosts that declare symbols override this method and stop when the processor returns false. */
    default boolean processDeclarations(com.intellij.psi.scope.PsiScopeProcessor processor, ResolveState state,
                                        PsiElement lastParent, PsiElement place) {
        return true;
    }

    void delete();
    default PsiElement add(PsiElement element) { return addBefore(element, null); }
    default PsiElement addBefore(PsiElement element, PsiElement anchor) {
        return LightTreeEdit.insert(this, element, anchor, true);
    }
    default PsiElement addAfter(PsiElement element, PsiElement anchor) {
        return LightTreeEdit.insert(this, element, anchor, false);
    }
    default void deleteChildRange(PsiElement first, PsiElement last) {
        LightTreeEdit.deleteRange(this, first, last);
    }
    default PsiElement replace(PsiElement element) {
        return LightTreeEdit.replace(this, java.util.Objects.requireNonNull(element));
    }
    String getText();
    TextRange getTextRange();
    default TextRange getTextRangeInParent() { return TextRange.from(getStartOffsetInParent(), getTextLength()); }
    default int getStartOffsetInParent() {
        var parent = getParent();
        return parent == null || this instanceof PsiFile ? 0 : getTextRange().getStartOffset() - parent.getTextRange().getStartOffset();
    }
    default char[] textToCharArray() { return getText().toCharArray(); }
    default boolean textContains(char character) { return getText().indexOf(character) >= 0; }
    default boolean textMatches(PsiElement element) { return textMatches(element.getText()); }
    int getTextLength();
    int getTextOffset();
    default PsiElement getNavigationElement() { return this; }
    PsiElement getParent();
    default PsiElement getContext() { return getParent(); }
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
    default PsiReference[] getReferences() {
        return this instanceof ContributedReferenceHost
                ? com.intellij.psi.impl.source.resolve.reference.ReferenceProvidersRegistry.getReferencesFromProviders(this)
                : PsiReference.EMPTY_ARRAY;
    }
    default PsiReference getReference() {
        var references = getReferences();
        return references.length == 1 ? references[0] : null;
    }
    default PsiReference findReferenceAt(int offset) { return com.intellij.psi.util.PsiTreeUtil.findReferenceAt(this, offset); }
    default boolean isEquivalentTo(PsiElement element) { return this == element; }
    default com.intellij.psi.search.GlobalSearchScope getResolveScope() {
        return com.intellij.psi.search.GlobalSearchScope.allScope(getProject());
    }
    default com.intellij.psi.search.SearchScope getUseScope() { return getResolveScope(); }
    default boolean isValid() { return true; }
    default boolean isPhysical() {
        var file = getContainingFile();
        return file != null && file != this && file.isPhysical();
    }
    default boolean isWritable() { return false; }
    default boolean textMatches(CharSequence text) { return getText().contentEquals(text); }
}
