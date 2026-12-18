package com.intellij.codeInspection;

import com.intellij.lang.annotation.ProblemGroup;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;

public interface ProblemDescriptor extends CommonProblemDescriptor {
    ProblemDescriptor[] EMPTY_ARRAY = new ProblemDescriptor[0];

    PsiElement getPsiElement();
    PsiElement getStartElement();
    PsiElement getEndElement();
    TextRange getTextRangeInElement();
    default String getTooltipTemplate() { return getDescriptionTemplate(); }
    int getLineNumber();
    ProblemHighlightType getHighlightType();
    boolean isAfterEndOfLine();
    void setTextAttributes(TextAttributesKey key);
    ProblemGroup getProblemGroup();
    void setProblemGroup(ProblemGroup group);
    boolean showTooltip();
}
