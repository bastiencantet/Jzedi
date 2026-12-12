package com.intellij.psi;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.Condition;
import com.intellij.psi.tree.IElementType;
import com.intellij.util.containers.JBIterable;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.Function;

/** Lazy, pre-order traversal of a PSI root and its descendants. */
public class SyntaxTraverser<T> implements Iterable<T> {
    private static final int MAX_DEPTH = 4_096;
    private static final int MAX_ELEMENTS = 1_048_576;
    private final JBIterable<T> elements;
    private final Function<? super T, IElementType> typeOf;

    private SyntaxTraverser(JBIterable<T> elements, Function<? super T, IElementType> typeOf) {
        this.elements = elements;
        this.typeOf = typeOf;
    }

    public static SyntaxTraverser<PsiElement> psiTraverser(PsiElement root) {
        var elements = JBIterable.<PsiElement>from(() -> new PsiIterator(root));
        return new SyntaxTraverser<>(elements, element -> {
            var node = element.getNode();
            return node == null ? null : node.getElementType();
        });
    }

    public SyntaxTraverser<T> filterTypes(Condition<? super IElementType> predicate) {
        Objects.requireNonNull(predicate);
        return new SyntaxTraverser<>(elements.filter(element -> {
            IElementType type = typeOf.apply(element);
            return type != null && predicate.value(type);
        }), typeOf);
    }

    public final <S> JBIterable<S> filter(Class<S> type) {
        return elements.filter(type);
    }

    @Override public final Iterator<T> iterator() { return elements.iterator(); }

    private static final class PsiIterator implements Iterator<PsiElement> {
        private final ArrayDeque<PsiElement> ancestors = new ArrayDeque<>();
        private PsiElement next;
        private boolean consumed;
        private int emitted;

        private PsiIterator(PsiElement root) { next = root; }

        @Override public boolean hasNext() {
            ProgressManager.checkCanceled();
            if (consumed) {
                seekNext();
                consumed = false;
            }
            return next != null;
        }

        @Override public PsiElement next() {
            if (!hasNext()) throw new NoSuchElementException();
            if (emitted == MAX_ELEMENTS) throw new IllegalStateException("PSI traversal exceeds its element limit");
            emitted++;
            consumed = true;
            return next;
        }

        private void seekNext() {
            // Defer reading a matched node's children until the caller asks for a successor.
            PsiElement child = next.getFirstChild();
            if (child != null) {
                if (child == next || ancestors.size() == MAX_DEPTH) {
                    throw new IllegalStateException("PSI traversal exceeds its depth limit or has a cyclic child");
                }
                ancestors.push(next);
                next = child;
                return;
            }
            var completed = next;
            while (!ancestors.isEmpty()) {
                ProgressManager.checkCanceled();
                var sibling = completed.getNextSibling();
                if (sibling == completed) throw new IllegalStateException("PSI traversal has a cyclic sibling");
                if (sibling != null) {
                    next = sibling;
                    return;
                }
                completed = ancestors.pop();
            }
            next = null;
        }
    }
}
