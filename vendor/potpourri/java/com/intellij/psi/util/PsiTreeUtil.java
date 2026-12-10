package com.intellij.psi.util;

import com.intellij.psi.PsiElement;
import com.intellij.psi.search.PsiElementProcessor;
import java.util.ArrayDeque;

public final class PsiTreeUtil {
    private PsiTreeUtil() {}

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
