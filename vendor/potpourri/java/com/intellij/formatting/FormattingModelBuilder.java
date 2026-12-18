package com.intellij.formatting;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.codeStyle.CodeStyleSettings;

public interface FormattingModelBuilder {
    default FormattingModel createModel(FormattingContext context) {
        return createModel(context.getPsiElement(), context.getFormattingRange(), context.getCodeStyleSettings(), context.getFormattingMode());
    }
    default TextRange getRangeAffectingIndent(PsiFile file, int offset, ASTNode node) { return null; }
    default FormattingModel createModel(PsiElement element, TextRange range, CodeStyleSettings settings, FormattingMode mode) {
        return createModel(element, settings, mode);
    }
    default FormattingModel createModel(PsiElement element, CodeStyleSettings settings, FormattingMode mode) {
        return createModel(element, settings);
    }
    default FormattingModel createModel(PsiElement element, CodeStyleSettings settings) {
        try {
            if (getClass().getMethod("createModel", FormattingContext.class).getDeclaringClass() != FormattingModelBuilder.class)
                return createModel(FormattingContext.create(element, settings));
        } catch (NoSuchMethodException impossible) { throw new AssertionError(impossible); }
        throw new UnsupportedOperationException("No formatting model implementation");
    }
}
