package com.intellij.patterns;

import com.intellij.lang.Language;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiErrorElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;
import com.intellij.psi.util.PsiTreeUtil;

public abstract class PsiElementPattern<T extends PsiElement, Self extends PsiElementPattern<T, Self>>
        extends TreeElementPattern<PsiElement, T, Self> {
    protected PsiElementPattern(Class<T> type) { super(type); }
    protected PsiElementPattern(InitialPatternCondition<T> condition) { super(condition); }

    @Override protected PsiElement[] getChildren(PsiElement element) { return element.getChildren(); }
    @Override protected PsiElement getParent(PsiElement element) { return element.getParent(); }

    public Self withElementType(IElementType type) {
        return where("withElementType", (element, context) -> elementType(element) == type);
    }

    public Self withElementType(TokenSet types) {
        return where("withElementType", (element, context) -> types.contains(elementType(element)));
    }

    public Self withElementType(ElementPattern<IElementType> pattern) {
        return where("withElementType", (element, context) -> pattern.accepts(elementType(element), context));
    }

    private static IElementType elementType(PsiElement element) {
        var node = element.getNode();
        return node == null ? null : node.getElementType();
    }

    public Self withText(String target) { return where("withText", (element, context) -> element.textMatches(target)); }
    public Self withoutText(String target) { return where("withoutText", (element, context) -> !element.textMatches(target)); }

    public Self withText(ElementPattern<?> pattern) {
        return where("withText", (element, context) -> pattern.accepts(element.getText(), context));
    }

    public Self withoutText(ElementPattern<?> pattern) {
        return where("withoutText", (element, context) -> !pattern.accepts(element.getText(), context));
    }

    public Self withTextLength(ElementPattern<?> pattern) {
        return where("withTextLength", (element, context) -> pattern.accepts(element.getTextLength(), context));
    }

    public Self notEmpty() { return withTextLengthLongerThan(0); }
    public Self withTextLengthLongerThan(int length) {
        return where("withTextLengthLongerThan", (element, context) -> element.getTextLength() > length);
    }

    public Self withName(String name) { return withName(StandardPatterns.string().equalTo(name)); }
    public Self withName(String... names) { return withName(StandardPatterns.string().oneOf(names)); }

    public Self withName(ElementPattern<String> pattern) {
        return where("withName", (element, context) -> element instanceof PsiNamedElement named
                && pattern.accepts(named.getName(), context));
    }

    public Self withLanguage(Language language) {
        return where("withLanguage", (element, context) -> language.equals(element.getLanguage()));
    }

    public Self inFile(ElementPattern<? extends PsiFile> pattern) {
        return where("inFile", (element, context) -> pattern.accepts(element.getContainingFile(), context));
    }

    public Self withTreeParent(ElementPattern<? extends PsiElement> pattern) {
        return where("withTreeParent", (element, context) -> {
            var node = element.getNode();
            var parent = node == null ? null : node.getTreeParent();
            return parent != null && pattern.accepts(parent.getPsi(), context);
        });
    }

    public Self afterLeaf(String... values) {
        return afterLeaf(PlatformPatterns.psiElement().withText(StandardPatterns.string().oneOf(values)));
    }

    public Self beforeLeaf(String... values) {
        return beforeLeaf(PlatformPatterns.psiElement().withText(StandardPatterns.string().oneOf(values)));
    }

    public Self afterLeaf(ElementPattern<? extends PsiElement> pattern) {
        return afterLeafSkipping(PlatformPatterns.psiElement().whitespaceCommentEmptyOrError(), pattern);
    }

    public Self beforeLeaf(ElementPattern<? extends PsiElement> pattern) {
        return beforeLeafSkipping(PlatformPatterns.psiElement().whitespaceCommentEmptyOrError(), pattern);
    }

    public Self afterLeafSkipping(ElementPattern<?> skip, ElementPattern<?> pattern) {
        return adjacentLeaf(false, skip, pattern);
    }

    public Self beforeLeafSkipping(ElementPattern<?> skip, ElementPattern<?> pattern) {
        return adjacentLeaf(true, skip, pattern);
    }

    private Self adjacentLeaf(boolean next, ElementPattern<?> skip, ElementPattern<?> pattern) {
        return where(next ? "beforeLeaf" : "afterLeaf", (element, context) -> {
            var leaf = next ? PsiTreeUtil.nextLeaf(element) : PsiTreeUtil.prevLeaf(element);
            while (leaf != null && skip.accepts(leaf, context)) {
                leaf = next ? PsiTreeUtil.nextLeaf(leaf) : PsiTreeUtil.prevLeaf(leaf);
            }
            return leaf != null && pattern.accepts(leaf, context);
        });
    }

    public Self whitespace() { return withElementType(TokenType.WHITE_SPACE); }

    public Self whitespaceCommentOrError() {
        return where("whitespaceCommentOrError", (element, context) ->
                elementType(element) == TokenType.WHITE_SPACE || element instanceof PsiComment || element instanceof PsiErrorElement);
    }

    public Self whitespaceCommentEmptyOrError() {
        return andOr(PlatformPatterns.psiElement().whitespaceCommentOrError(),
                PlatformPatterns.psiElement().withTextLength(StandardPatterns.instanceOf(Integer.class).equalTo(0)));
    }

    public static class Capture<T extends PsiElement> extends PsiElementPattern<T, Capture<T>> {
        protected Capture(Class<T> type) { super(type); }
        protected Capture(InitialPatternCondition<T> condition) { super(condition); }
    }
}
