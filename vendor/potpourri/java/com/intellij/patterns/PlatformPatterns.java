package com.intellij.patterns;

import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;

public class PlatformPatterns extends StandardPatterns {
    public static PsiElementPattern.Capture<PsiElement> psiElement() { return psiElement(PsiElement.class); }

    public static <T extends PsiElement> PsiElementPattern.Capture<T> psiElement(Class<T> type) {
        return new PsiElementPattern.Capture<>(type);
    }

    public static PsiElementPattern.Capture<PsiElement> psiElement(IElementType type) {
        return psiElement().withElementType(type);
    }

    public static PsiElementPattern.Capture<PsiComment> psiComment() { return psiElement(PsiComment.class); }

    public static PsiFilePattern.Capture<PsiFile> psiFile() { return psiFile(PsiFile.class); }

    public static <T extends PsiFile> PsiFilePattern.Capture<T> psiFile(Class<T> type) {
        return new PsiFilePattern.Capture<>(type);
    }
}
