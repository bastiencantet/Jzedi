package com.intellij.psi.util;

import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiErrorElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.SyntaxTraverser;
import com.intellij.psi.search.PsiElementProcessor;
import java.util.ArrayDeque;
import java.util.Objects;

public final class PsiTreeUtil {
    private PsiTreeUtil() {}

    public static <T extends PsiElement> T getChildOfType(PsiElement element, Class<T> type) {
        if (type == null) throw new IllegalArgumentException("Expected a PSI child type");
        if (element == null) return null;
        for (var child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (type.isInstance(child)) return type.cast(child);
        }
        return null;
    }

    public static <T extends PsiElement> java.util.List<T> getChildrenOfTypeAsList(
            PsiElement element, Class<? extends T> type) {
        if (element == null) return java.util.List.of();
        var result = new java.util.ArrayList<T>();
        for (var child : element.getChildren()) if (type.isInstance(child)) result.add(type.cast(child));
        return result;
    }

    public static int countChildrenOfType(PsiElement element, Class<? extends PsiElement> type) {
        if (element == null || type == null) throw new IllegalArgumentException("Expected a PSI element and type");
        int count = 0;
        for (var child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (type.isInstance(child)) count++;
        }
        return count;
    }

    public static boolean hasErrorElements(PsiElement root) {
        if (root == null) throw new IllegalArgumentException("Expected a PSI root");
        return !processElements(root, element -> !(element instanceof PsiErrorElement));
    }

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

    public static boolean processElements(PsiElement root, PsiElementProcessor<? super PsiElement> processor) {
        if (processor == null) throw new IllegalArgumentException("Expected a PSI processor");
        if (root == null) return true;
        for (var element : SyntaxTraverser.psiTraverser(root)) {
            if (!processor.execute(element)) return false;
        }
        return true;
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
