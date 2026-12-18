package com.intellij.psi;

import java.util.Arrays;
import java.util.Collection;
import java.util.Objects;

public class PsiElementResolveResult implements ResolveResult {
    private final PsiElement element;
    private final boolean valid;

    public PsiElementResolveResult(PsiElement element) { this(element, true); }
    public PsiElementResolveResult(PsiElement element, boolean valid) {
        this.element = Objects.requireNonNull(element);
        this.valid = valid;
    }

    @Override public PsiElement getElement() { return element; }
    @Override public boolean isValidResult() { return valid; }
    @Override public boolean equals(Object other) { return other instanceof PsiElementResolveResult result && element.equals(result.element); }
    @Override public int hashCode() { return element.hashCode(); }
    @Override public String toString() { return element.toString(); }

    public static ResolveResult[] createResults(Collection<? extends PsiElement> elements) {
        return elements.stream().map(PsiElementResolveResult::new).toArray(ResolveResult[]::new);
    }
    public static ResolveResult[] createResults(PsiElement... elements) { return createResults(Arrays.asList(elements)); }
}
