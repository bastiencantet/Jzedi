package com.intellij.psi.impl;

import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.meta.PsiMetaData;
import com.intellij.psi.meta.PsiMetaOwner;
import com.intellij.psi.meta.PsiPresentableMetaData;
import java.util.Objects;
import javax.swing.Icon;

public abstract class RenameableFakePsiElement extends FakePsiElement implements PsiMetaOwner, PsiPresentableMetaData {
    private final PsiElement parent;
    protected RenameableFakePsiElement(PsiElement parent) { this.parent = Objects.requireNonNull(parent); }
    @Override public PsiElement getParent() { return parent; }
    @Override public abstract String getName();
    @Override public Language getLanguage() {
        var file = getContainingFile();
        return file == null ? parent.getLanguage() : file.getLanguage();
    }
    @Override public Project getProject() { return parent.getProject(); }
    @Override public PsiMetaData getMetaData() { return this; }
    @Override public PsiElement getDeclaration() { return this; }
    @Override public String getName(PsiElement context) { return getName(); }
    @Override public void init(PsiElement element) { /* Bound to the declaration at construction. */ }
    @Override public final Icon getIcon(boolean unused) { return getIcon(); }
    @Override public TextRange getTextRange() { return TextRange.EMPTY_RANGE; }
}
