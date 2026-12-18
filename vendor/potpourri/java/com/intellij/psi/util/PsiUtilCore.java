package com.intellij.psi.util;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.tree.IElementType;

public class PsiUtilCore {
    public PsiUtilCore() {}

    public static IElementType getElementType(ASTNode node) { return node == null ? null : node.getElementType(); }
    public static IElementType getElementType(PsiElement element) { return element == null ? null : getElementType(element.getNode()); }

    public static PsiElement getElementAtOffset(PsiFile file, int offset) {
        var element = file.findElementAt(offset);
        if (element == null && offset > 0) element = file.findElementAt(offset - 1);
        return element == null ? file : element;
    }

    public static Language getLanguageAtOffset(PsiFile file, int offset) {
        for (int position = offset; position >= 0; ) {
            var element = file.findElementAt(position);
            if (element == null) break;
            if (!(element instanceof PsiWhiteSpace)) return element.getLanguage();
            var previous = element.getTextRange().getStartOffset() - 1;
            if (previous >= position) break;
            position = previous;
        }
        return file.getLanguage();
    }

    public static VirtualFile getVirtualFile(PsiElement element) {
        if (element == null || !element.isValid()) return null;
        var file = element instanceof PsiFile psiFile ? psiFile : element.getContainingFile();
        return file == null ? null : file.getVirtualFile();
    }
}
