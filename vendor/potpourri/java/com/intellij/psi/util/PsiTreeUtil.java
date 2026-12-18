package com.intellij.psi.util;

import com.intellij.openapi.util.Condition;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiErrorElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileSystemItem;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceService;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.SyntaxTraverser;
import com.intellij.psi.search.PsiElementProcessor;
import java.lang.reflect.Array;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

public class PsiTreeUtil {
    public PsiTreeUtil() {}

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
        return getParentOfType(element, type, true);
    }

    public static <T extends PsiElement> T getParentOfType(PsiElement element, Class<T> type, boolean strict) {
        return getParentOfType(element, strict, Objects.requireNonNull(type));
    }

    @SafeVarargs
    public static <T extends PsiElement> T getParentOfType(PsiElement element, Class<T> type, boolean strict,
                                                           Class<? extends PsiElement>... stopAt) {
        Objects.requireNonNull(type);
        Objects.requireNonNull(stopAt);
        for (var parent = parentSearchStart(element, strict); parent != null; parent = parent.getParent()) {
            if (type.isInstance(parent)) return type.cast(parent);
            if (parent instanceof PsiFile || instanceOf(parent, stopAt)) break;
        }
        return null;
    }

    @SafeVarargs
    public static <T extends PsiElement> T getParentOfType(PsiElement element, Class<? extends T>... types) {
        return getParentOfType(element, true, types);
    }

    @SafeVarargs
    public static <T extends PsiElement> T getNonStrictParentOfType(PsiElement element, Class<? extends T>... types) {
        return getParentOfType(element, false, types);
    }

    @SafeVarargs
    public static <T extends PsiElement> T getParentOfType(PsiElement element, boolean strict,
                                                           Class<? extends T>... types) {
        Objects.requireNonNull(types);
        for (var parent = parentSearchStart(element, strict); parent != null; parent = parent.getParent()) {
            T match = castToAnyType(parent, types);
            if (match != null) return match;
            if (parent instanceof PsiFile) break;
        }
        return null;
    }

    private static PsiElement parentSearchStart(PsiElement element, boolean strict) {
        if (!strict || element == null) return element;
        return element instanceof PsiFile ? null : element.getParent();
    }

    public static <T extends PsiElement> T getTopmostParentOfType(PsiElement element, Class<T> type) {
        T top = null;
        for (var parent = getParentOfType(element, type); parent != null; parent = getParentOfType(parent, type)) {
            top = parent;
        }
        return top;
    }

    public static PsiElement findFirstParent(PsiElement element, Condition<? super PsiElement> condition) {
        return findFirstParent(element, false, condition);
    }

    public static PsiElement findFirstParent(PsiElement element, boolean strict, Condition<? super PsiElement> condition) {
        Objects.requireNonNull(condition);
        if (strict && element != null) element = element.getParent();
        for (var parent = element; parent != null; parent = parent.getParent()) {
            if (condition.value(parent)) return parent;
        }
        return null;
    }

    public static boolean instanceOf(Object object, Class<?>... types) {
        if (object == null) return false;
        for (Class<?> type : types) {
            if (type.isInstance(object)) return true;
        }
        return false;
    }

    private static <T extends PsiElement> T castToAnyType(PsiElement element, Class<? extends T>[] types) {
        for (Class<? extends T> type : types) {
            if (type.isInstance(element)) return type.cast(element);
        }
        return null;
    }

    public static <T extends PsiElement> T findChildOfType(PsiElement element, Class<T> type) {
        return findChildOfType(element, type, true);
    }

    public static <T extends PsiElement> T findChildOfType(PsiElement element, Class<T> type, boolean strict) {
        return findChildOfType(element, type, strict, null);
    }

    public static <T extends PsiElement> T findChildOfType(PsiElement element, Class<T> type, boolean strict,
                                                           Class<? extends PsiElement> stopAt) {
        Objects.requireNonNull(type);
        for (var child : SyntaxTraverser.psiTraverser(element)) {
            if (strict && child == element) continue;
            if (type.isInstance(child)) return type.cast(child);
            if (stopAt != null && stopAt.isInstance(child)) break;
        }
        return null;
    }

    @SafeVarargs
    public static <T extends PsiElement> T findChildOfAnyType(PsiElement element, Class<? extends T>... types) {
        return findChildOfAnyType(element, true, types);
    }

    @SafeVarargs
    public static <T extends PsiElement> T findChildOfAnyType(PsiElement element, boolean strict,
                                                              Class<? extends T>... types) {
        Objects.requireNonNull(types);
        for (var child : SyntaxTraverser.psiTraverser(element)) {
            if (strict && child == element) continue;
            T match = castToAnyType(child, types);
            if (match != null) return match;
        }
        return null;
    }

    public static <T extends PsiElement> Collection<T> findChildrenOfType(PsiElement element, Class<? extends T> type) {
        return findChildrenOfAnyType(element, true, type);
    }

    @SafeVarargs
    public static <T extends PsiElement> Collection<T> findChildrenOfAnyType(PsiElement element,
                                                                            Class<? extends T>... types) {
        return findChildrenOfAnyType(element, true, types);
    }

    @SafeVarargs
    public static <T extends PsiElement> Collection<T> findChildrenOfAnyType(PsiElement element, boolean strict,
                                                                            Class<? extends T>... types) {
        Objects.requireNonNull(types);
        var matches = new ArrayList<T>();
        for (var child : SyntaxTraverser.psiTraverser(element)) {
            if (strict && child == element) continue;
            T match = castToAnyType(child, types);
            if (match != null) matches.add(match);
        }
        return List.copyOf(matches);
    }

    public static <T extends PsiElement> T[] getChildrenOfType(PsiElement element, Class<T> type) {
        Objects.requireNonNull(type);
        var matches = getChildrenOfAnyType(element, type);
        if (matches.isEmpty()) return null;
        @SuppressWarnings("unchecked")
        T[] result = (T[]) Array.newInstance(type, matches.size());
        return matches.toArray(result);
    }

    @SafeVarargs
    public static <T extends PsiElement> T getChildOfAnyType(PsiElement element, Class<? extends T>... types) {
        if (element == null) return null;
        for (var child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            T match = castToAnyType(child, types);
            if (match != null) return match;
        }
        return null;
    }

    @SafeVarargs
    public static <T extends PsiElement> List<T> getChildrenOfAnyType(PsiElement element, Class<? extends T>... types) {
        if (element == null) return List.of();
        var matches = new ArrayList<T>();
        for (var child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            T match = castToAnyType(child, types);
            if (match != null) matches.add(match);
        }
        return matches.isEmpty() ? List.of() : matches;
    }

    public static <T extends PsiElement> T getNextSiblingOfType(PsiElement element, Class<T> type) {
        return siblingOfType(element, type, true);
    }

    public static <T extends PsiElement> T getPrevSiblingOfType(PsiElement element, Class<T> type) {
        return siblingOfType(element, type, false);
    }

    private static <T extends PsiElement> T siblingOfType(PsiElement element, Class<T> type, boolean forward) {
        Objects.requireNonNull(type);
        for (var sibling = adjacentSibling(element, forward); sibling != null; sibling = adjacentSibling(sibling, forward)) {
            if (type.isInstance(sibling)) return type.cast(sibling);
        }
        return null;
    }

    private static PsiElement adjacentSibling(PsiElement element, boolean forward) {
        if (element == null) return null;
        return forward ? element.getNextSibling() : element.getPrevSibling();
    }

    public static PsiElement findCommonParent(PsiElement first, PsiElement second) {
        Objects.requireNonNull(first);
        Objects.requireNonNull(second);
        if (first == second) return first;

        var ancestors = new HashSet<PsiElement>();
        for (var parent = first; parent != null; parent = parent.getParent()) {
            if (!ancestors.add(parent)) break;
        }
        var seen = new HashSet<PsiElement>();
        for (var parent = second; parent != null && seen.add(parent); parent = parent.getParent()) {
            if (ancestors.contains(parent)) return parent;
        }
        return null;
    }

    public static PsiElement findCommonParent(List<? extends PsiElement> elements) {
        PsiElement common = null;
        for (var element : elements) {
            if (element == null) continue;
            common = common == null ? element : findCommonParent(common, element);
            if (common == null) return null;
        }
        return common;
    }

    public static PsiElement findCommonParent(PsiElement... elements) {
        return findCommonParent(Arrays.asList(elements));
    }

    @SafeVarargs
    public static PsiElement skipParentsOfType(PsiElement element, Class<? extends PsiElement>... types) {
        return findFirstParent(element, true, parent -> !instanceOf(parent, types));
    }

    @SafeVarargs
    public static PsiElement skipSiblingsForward(PsiElement element, Class<? extends PsiElement>... types) {
        return skipSiblings(element, true, types);
    }

    @SafeVarargs
    public static PsiElement skipSiblingsBackward(PsiElement element, Class<? extends PsiElement>... types) {
        return skipSiblings(element, false, types);
    }

    private static PsiElement skipSiblings(PsiElement element, boolean forward, Class<?>[] types) {
        for (var sibling = adjacentSibling(element, forward); sibling != null; sibling = adjacentSibling(sibling, forward)) {
            if (!instanceOf(sibling, types)) return sibling;
        }
        return null;
    }

    public static PsiElement getDeepestFirst(PsiElement element) {
        return deepestChild(element, true);
    }

    public static PsiElement getDeepestLast(PsiElement element) {
        return deepestChild(element, false);
    }

    private static PsiElement deepestChild(PsiElement element, boolean first) {
        for (var current = element; ; ) {
            var child = first ? current.getFirstChild() : current.getLastChild();
            if (child == null) return current;
            current = child;
        }
    }

    public static PsiElement nextLeaf(PsiElement element, boolean skipEmpty) {
        return adjacentLeaf(element, true, skipEmpty);
    }

    public static PsiElement prevLeaf(PsiElement element, boolean skipEmpty) {
        return adjacentLeaf(element, false, skipEmpty);
    }

    private static PsiElement adjacentLeaf(PsiElement element, boolean forward, boolean skipEmpty) {
        while (!(element instanceof PsiFileSystemItem || element instanceof PsiDirectory)) {
            var sibling = adjacentSibling(Objects.requireNonNull(element), forward);
            if (sibling != null) {
                element = deepestChild(sibling, forward);
                if (!skipEmpty || element.getTextLength() != 0) return element;
            } else {
                element = element.getParent();
                if (element == null) return null;
            }
        }
        return null;
    }

    public static PsiElement nextVisibleLeaf(PsiElement element) {
        return visibleLeaf(element, true, false);
    }

    public static PsiElement prevVisibleLeaf(PsiElement element) {
        return visibleLeaf(element, false, false);
    }

    public static PsiElement nextCodeLeaf(PsiElement element) {
        return visibleLeaf(element, true, true);
    }

    public static PsiElement prevCodeLeaf(PsiElement element) {
        return visibleLeaf(element, false, true);
    }

    private static PsiElement deepestVisibleLeaf(PsiElement element, boolean forward) {
        var deepest = deepestChild(element, forward);
        return StringUtil.isEmptyOrSpaces(deepest.getText()) ? visibleLeaf(deepest, forward, false) : deepest;
    }

    private static PsiElement visibleLeaf(PsiElement element, boolean forward, boolean skipComments) {
        for (var leaf = adjacentLeaf(element, forward, true); leaf != null; leaf = adjacentLeaf(leaf, forward, true)) {
            if (StringUtil.isEmptyOrSpaces(leaf.getText())) continue;
            if (!skipComments || getParentOfType(leaf, PsiComment.class, false) == null) return leaf;
        }
        return null;
    }

    // BEGIN GENERATED API ADAPTERS
    public static com.intellij.psi.PsiElement firstChild(com.intellij.psi.PsiElement element) {
        return getDeepestFirst(element);
    }

    public static com.intellij.psi.PsiElement getDeepestVisibleFirst(com.intellij.psi.PsiElement element) {
        return deepestVisibleLeaf(element, true);
    }

    public static com.intellij.psi.PsiElement getDeepestVisibleLast(com.intellij.psi.PsiElement element) {
        return deepestVisibleLeaf(element, false);
    }

    public static com.intellij.psi.PsiElement lastChild(com.intellij.psi.PsiElement element) {
        return getDeepestLast(element);
    }

    public static com.intellij.psi.PsiElement nextLeaf(com.intellij.psi.PsiElement element) {
        return nextLeaf(element, false);
    }

    public static com.intellij.psi.PsiElement prevLeaf(com.intellij.psi.PsiElement element) {
        return prevLeaf(element, false);
    }

    public static com.intellij.psi.PsiElement skipWhitespacesAndCommentsBackward(com.intellij.psi.PsiElement element) {
        return skipSiblingsBackward(element, PsiWhiteSpace.class, PsiComment.class);
    }

    public static com.intellij.psi.PsiElement skipWhitespacesAndCommentsForward(com.intellij.psi.PsiElement element) {
        return skipSiblingsForward(element, PsiWhiteSpace.class, PsiComment.class);
    }

    public static com.intellij.psi.PsiElement skipWhitespacesBackward(com.intellij.psi.PsiElement element) {
        return skipSiblingsBackward(element, PsiWhiteSpace.class);
    }

    public static com.intellij.psi.PsiElement skipWhitespacesForward(com.intellij.psi.PsiElement element) {
        return skipSiblingsForward(element, PsiWhiteSpace.class);
    }
    // END GENERATED API ADAPTERS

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

    public static PsiReference findReferenceAt(PsiElement root, int offset) {
        if (offset < 0 || offset >= root.getTextLength() || !root.isValid()) return null;
        int absolute = Math.addExact(root.getTextRange().getStartOffset(), offset);
        var leaf = root.findElementAt(offset);
        if (leaf == null) leaf = root;
        for (var element = leaf; element != null; element = element.getParent()) {
            var range = element.getTextRange();
            if (range == null || !range.containsOffset(absolute)) break;
            int relative = absolute - range.getStartOffset();
            var hints = new PsiReferenceService.Hints(null, relative);
            for (var reference : PsiReferenceService.getService().getReferences(element, hints)) {
                if (reference.getElement() == element && reference.getRangeInElement().containsOffset(relative)) return reference;
            }
            if (element instanceof com.intellij.psi.HintedReferenceHost host
                    && !host.shouldAskParentForReferences(hints)) break;
            if (element == root || element instanceof PsiFile) break;
        }
        return null;
    }

    public static <T extends PsiElement> T findElementOfClassAtOffset(PsiFile file, int offset, Class<T> type, boolean strict) {
        return findElementOfClassAtOffsetWithStopSet(file, offset, type, strict);
    }

    @SafeVarargs
    public static <T extends PsiElement> T findElementOfClassAtOffsetWithStopSet(PsiFile file, int offset, Class<T> type,
            boolean strict, Class<? extends PsiElement>... stopAt) {
        T closest = null;
        for (var root : file.getViewProvider().getAllFiles()) {
            var leaf = root.findElementAt(offset);
            var match = getParentOfType(leaf, type, strict, stopAt);
            if (match == null || strict && match.getTextRange().getStartOffset() != offset) continue;
            if (closest == null || closest.getTextRange().contains(match.getTextRange())) closest = match;
        }
        return closest;
    }

    @SafeVarargs
    public static <T extends PsiElement> Collection<T> collectElementsOfType(PsiElement root, Class<T>... types) {
        return findChildrenOfAnyType(root, false, types);
    }

    public static PsiElement[] collectElements(PsiElement root, PsiElementFilter filter) {
        var result = new ArrayList<PsiElement>();
        for (var element : SyntaxTraverser.psiTraverser(root)) if (filter.isAccepted(element)) result.add(element);
        return result.toArray(PsiElement.EMPTY_ARRAY);
    }

    public static boolean isContextAncestor(PsiElement ancestor, PsiElement element, boolean strict) {
        if (ancestor == null || element == null) return false;
        for (var current = strict ? element.getContext() : element; current != null; current = current.getContext()) {
            if (current == ancestor) return true;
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
