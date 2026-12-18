package com.intellij.psi.util;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiErrorElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.SyntaxTraverser;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;
import com.intellij.util.containers.JBIterable;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.function.UnaryOperator;
import kotlin.jvm.functions.Function1;
import kotlin.sequences.Sequence;

public final class PsiTreeUtilKt {
    private PsiTreeUtilKt() {}

    public static int getStartOffset(PsiElement element) { return element.getTextRange().getStartOffset(); }
    public static int getEndOffset(PsiElement element) { return element.getTextRange().getEndOffset(); }
    public static IElementType getElementType(PsiElement element) { return PsiUtilCore.getElementType(element); }
    public static PsiElement validOrNull(PsiElement element) { return element != null && element.isValid() ? element : null; }
    public static boolean isAncestor(PsiElement ancestor, PsiElement element, boolean strict) {
        return PsiTreeUtil.isAncestor(ancestor, element, strict);
    }
    public static boolean isAncestor$default(PsiElement ancestor, PsiElement element, boolean strict, int mask, Object unused) {
        return isAncestor(ancestor, element, (mask & 2) == 0 && strict);
    }

    private static PsiElement parentInFile(PsiElement element) { return element instanceof PsiFile ? null : element.getParent(); }
    private static PsiElement contextInFile(PsiElement element) { return element instanceof PsiFile ? null : element.getContext(); }

    public static Sequence<PsiElement> parents(PsiElement element, boolean withSelf) {
        return chain(withSelf ? element : parentInFile(element), PsiTreeUtilKt::parentInFile);
    }
    public static Sequence<PsiElement> parents(PsiElement element) { return parents(element, true); }
    public static Sequence<PsiElement> getParentsWithSelf(PsiElement element) { return parents(element, true); }
    public static Sequence<PsiElement> getParents(PsiElement element) { return parents(element, false); }
    public static Sequence<PsiElement> contexts(PsiElement element, boolean withSelf) {
        return chain(withSelf ? element : contextInFile(element), PsiTreeUtilKt::contextInFile);
    }

    public static <T extends PsiElement> Sequence<T> parentsOfType(PsiElement element, Class<T> type) {
        return parentsOfType(element, type, true);
    }
    public static <T extends PsiElement> Sequence<T> parentsOfType(PsiElement element, Class<T> type, boolean withSelf) {
        return () -> JBIterable.<PsiElement>from(() -> parents(element, withSelf).iterator()).<T>filter(type).iterator();
    }
    public static <T extends PsiElement> Sequence<T> parentsOfType$default(PsiElement element, Class<T> type,
            boolean withSelf, int mask, Object unused) {
        return parentsOfType(element, type, (mask & 2) != 0 || withSelf);
    }

    public static PsiElement findParentInFile(PsiElement element, boolean withSelf, Function1<? super PsiElement, Boolean> condition) {
        var iterator = parents(element, withSelf).iterator();
        while (iterator.hasNext()) {
            var parent = iterator.next();
            if (condition.invoke(parent)) return parent;
        }
        return null;
    }
    public static PsiElement findParentInFile$default(PsiElement element, boolean withSelf,
            Function1<? super PsiElement, Boolean> condition, int mask, Object unused) {
        return findParentInFile(element, (mask & 1) == 0 && withSelf, condition);
    }
    public static PsiElement findTopmostParentInFile(PsiElement element, boolean withSelf,
            Function1<? super PsiElement, Boolean> condition) {
        PsiElement found = null;
        var iterator = parents(element, withSelf).iterator();
        while (iterator.hasNext()) {
            var parent = iterator.next();
            if (condition.invoke(parent)) found = parent;
        }
        return found;
    }
    public static PsiElement findTopmostParentInFile$default(PsiElement element, boolean withSelf,
            Function1<? super PsiElement, Boolean> condition, int mask, Object unused) {
        return findTopmostParentInFile(element, (mask & 1) == 0 && withSelf, condition);
    }

    public static Sequence<PsiElement> siblings(PsiElement element, boolean forward, boolean withSelf) {
        UnaryOperator<PsiElement> next = forward ? PsiElement::getNextSibling : PsiElement::getPrevSibling;
        return chain(withSelf ? element : next.apply(element), next);
    }
    public static Sequence<PsiElement> siblings(PsiElement element, boolean forward) { return siblings(element, forward, false); }
    public static Sequence<PsiElement> siblings$default(PsiElement element, boolean forward, boolean withSelf, int mask, Object unused) {
        return siblings(element, (mask & 1) != 0 || forward, (mask & 2) != 0 || withSelf);
    }
    public static Sequence<PsiElement> siblings$default(PsiElement element, boolean forward, int mask, Object unused) {
        return siblings(element, (mask & 1) != 0 || forward);
    }
    public static PsiElement firstLeaf(PsiElement element) { return PsiTreeUtil.getDeepestFirst(element); }
    public static PsiElement getFirstLeaf(PsiElement element) { return firstLeaf(element); }
    public static PsiElement lastLeaf(PsiElement element) { return PsiTreeUtil.getDeepestLast(element); }
    public static PsiElement prevLeaf(PsiElement element, boolean skipEmpty) { return PsiTreeUtil.prevLeaf(element, skipEmpty); }
    public static PsiElement nextLeaf(PsiElement element, boolean skipEmpty) { return PsiTreeUtil.nextLeaf(element, skipEmpty); }
    public static PsiElement prevLeaf$default(PsiElement element, boolean skipEmpty, int mask, Object unused) {
        return prevLeaf(element, (mask & 1) == 0 && skipEmpty);
    }
    public static PsiElement nextLeaf$default(PsiElement element, boolean skipEmpty, int mask, Object unused) {
        return nextLeaf(element, (mask & 1) == 0 && skipEmpty);
    }
    public static PsiElement prevLeaf(PsiElement element, Function1<? super PsiElement, Boolean> condition) {
        return firstMatching(getPrevLeafs(element), condition);
    }
    public static PsiElement nextLeaf(PsiElement element, Function1<? super PsiElement, Boolean> condition) {
        return firstMatching(getNextLeafs(element), condition);
    }
    private static PsiElement firstMatching(Sequence<PsiElement> sequence, Function1<? super PsiElement, Boolean> condition) {
        var elements = sequence.iterator();
        while (elements.hasNext()) {
            var element = elements.next();
            if (condition.invoke(element)) return element;
        }
        return null;
    }
    public static Sequence<PsiElement> getPrevLeafs(PsiElement element) { return chain(PsiTreeUtil.prevLeaf(element), PsiTreeUtil::prevLeaf); }
    public static Sequence<PsiElement> getNextLeafs(PsiElement element) { return chain(PsiTreeUtil.nextLeaf(element), PsiTreeUtil::nextLeaf); }
    public static Sequence<PsiElement> childLeafs(PsiElement element, boolean forward) {
        var last = forward ? lastLeaf(element) : firstLeaf(element);
        var first = forward ? firstLeaf(element) : lastLeaf(element);
        return chain(first, leaf -> leaf == last ? null : forward ? PsiTreeUtil.nextLeaf(leaf) : PsiTreeUtil.prevLeaf(leaf));
    }
    public static Sequence<PsiElement> childLeafs$default(PsiElement element, boolean forward, int mask, Object unused) {
        return childLeafs(element, (mask & 1) != 0 || forward);
    }

    public static Sequence<PsiElement> descendants(PsiElement element, boolean withSelf,
            Function1<? super PsiElement, Boolean> canGoInside) {
        return () -> new Iterator<>() {
            private final ArrayDeque<PsiElement> pending = initial();
            private PsiElement last;

            private ArrayDeque<PsiElement> initial() {
                var result = new ArrayDeque<PsiElement>();
                if (withSelf) result.push(element);
                else pushChildren(result, element);
                return result;
            }

            @Override public boolean hasNext() {
                ProgressManager.checkCanceled();
                if (last != null) {
                    var parent = last;
                    last = null;
                    if (canGoInside.invoke(parent)) pushChildren(pending, parent);
                }
                return !pending.isEmpty();
            }

            @Override public PsiElement next() {
                if (!hasNext()) throw new NoSuchElementException();
                return last = pending.pop();
            }
        };
    }
    public static Sequence<PsiElement> descendants$default(PsiElement element, boolean withSelf,
            Function1<? super PsiElement, Boolean> canGoInside, int mask, Object unused) {
        return descendants(element, (mask & 1) == 0 && withSelf, (mask & 2) != 0 ? ignored -> true : canGoInside);
    }
    private static void pushChildren(ArrayDeque<PsiElement> pending, PsiElement parent) {
        for (var child = parent.getLastChild(); child != null; child = child.getPrevSibling()) pending.push(child);
    }

    public static <T extends PsiElement> Sequence<T> skipTokens(Sequence<? extends T> elements, TokenSet tokens) {
        return () -> JBIterable.<T>from(() -> new Iterator<T>() {
            private final Iterator<? extends T> source = elements.iterator();
            @Override public boolean hasNext() { return source.hasNext(); }
            @Override public T next() { return source.next(); }
        }).filter(element -> !tokens.contains(getElementType(element))).iterator();
    }

    public static boolean hasErrorElementInRange(PsiFile file, TextRange range) {
        for (var element : SyntaxTraverser.psiTraverser(file)) {
            if (element instanceof PsiErrorElement && range.intersects(element.getTextRange())) return true;
        }
        return false;
    }
    public static int startOffsetInAncestor(PsiElement element, PsiElement ancestor) {
        if (!PsiTreeUtil.isAncestor(ancestor, element, false)) throw new IllegalArgumentException("Expected a PSI ancestor");
        return getStartOffset(element) - getStartOffset(ancestor);
    }

    private static Sequence<PsiElement> chain(PsiElement start, UnaryOperator<PsiElement> step) {
        return () -> new Iterator<>() {
            private PsiElement next = start;
            private boolean consumed;
            @Override public boolean hasNext() {
                ProgressManager.checkCanceled();
                if (consumed) {
                    next = step.apply(next);
                    consumed = false;
                }
                return next != null;
            }
            @Override public PsiElement next() {
                if (!hasNext()) throw new NoSuchElementException();
                consumed = true;
                return next;
            }
        };
    }
}
