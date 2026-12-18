package com.intellij.formatting;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.codeStyle.CodeStyleSettings;

public class FormattingContext extends UserDataHolderBase {
    private final PsiElement element;
    private final TextRange range;
    private final CodeStyleSettings settings;
    private final FormattingMode mode;
    private FormattingContext(PsiElement element, TextRange range, CodeStyleSettings settings, FormattingMode mode) {
        this.element = element;
        this.range = range;
        this.settings = settings;
        this.mode = mode;
    }
    public FormattingContext withPsiElement(PsiElement other) { return create(other, range, settings, mode); }
    public PsiFile getContainingFile() { return element.getContainingFile(); }
    public ASTNode getNode() { return element.getNode(); }
    public Project getProject() { return element.getProject(); }
    public PsiElement getPsiElement() { return element; }
    public TextRange getFormattingRange() { return range; }
    public CodeStyleSettings getCodeStyleSettings() { return settings; }
    public FormattingMode getFormattingMode() { return mode; }
    public VirtualFile getVirtualFile() { return getContainingFile().getVirtualFile(); }
    public static FormattingContext create(PsiElement element, TextRange range, CodeStyleSettings settings, FormattingMode mode) {
        return new FormattingContext(element, range, settings, mode);
    }
    public static FormattingContext create(PsiElement element, CodeStyleSettings settings, FormattingMode mode) {
        return create(element, element.getTextRange(), settings, mode);
    }
    public static FormattingContext create(PsiElement element, CodeStyleSettings settings) {
        return create(element, settings, FormattingMode.REFORMAT);
    }
    @Override public String toString() { return mode + " " + element + " " + range; }
}
