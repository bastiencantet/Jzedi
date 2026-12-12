package com.intellij.psi.util;

import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.search.PsiElementProcessor;
import java.util.ArrayDeque;
import java.util.Objects;

public final class PsiTreeUtil {
    private PsiTreeUtil() {}

    public static <T extends PsiElement> T getParentOfType(PsiElement element, Class<T> type) {
        Objects.requireNonNull(type);
        if (element == null || element instanceof PsiFile) return null;
        for (var parent = element.getParent(); parent != null; parent = parent.getParent()) {
            if (type.isInstance(parent)) return type.cast(parent);
            if (parent instanceof PsiFile) break;
        }
        return null;
    }

    public static boolean isAncestor(PsiElement ancestor, PsiElement element, boolean strict) {
        Objects.requireNonNull(element);
        if (ancestor == null) return false;
        boolean withinFile = !(ancestor instanceof PsiFile || ancestor instanceof PsiDirectory);
        for (var current = strict ? element.getParent() : element; current != null; current = current.getParent()) {
            if (current.equals(ancestor)) return true;
            if (withinFile && current instanceof PsiFile) break;
        }
        return false;
    }

    public static <T extends PsiElement> boolean processElements(PsiElement root, Class<T> type,
                                                                  PsiElementProcessor<? super T> processor) {
        if (root == null) return true;
        var pending = new ArrayDeque<PsiElement>();
        pending.push(root);
        while (!pending.isEmpty()) {
            var element = pending.pop();
            if (type.isInstance(element) && !processor.execute(type.cast(element))) return false;
            var children = element.getChildren();
            for (int i = children.length - 1; i >= 0; i--) pending.push(children[i]);
        }
        return true;
    }
}
