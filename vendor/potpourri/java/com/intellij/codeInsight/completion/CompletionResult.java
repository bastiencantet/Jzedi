package com.intellij.codeInsight.completion;

import com.intellij.codeInsight.lookup.LookupElement;
import java.util.Objects;

public class CompletionResult {
    private final LookupElement element;
    private final PrefixMatcher matcher;
    private final CompletionSorter sorter;

    private CompletionResult(LookupElement element, PrefixMatcher matcher, CompletionSorter sorter) {
        this.element = Objects.requireNonNull(element);
        this.matcher = Objects.requireNonNull(matcher);
        this.sorter = Objects.requireNonNull(sorter);
    }

    public static CompletionResult wrap(LookupElement element, PrefixMatcher matcher, CompletionSorter sorter) {
        return matcher.prefixMatches(element) ? new CompletionResult(element, matcher, sorter) : null;
    }

    public PrefixMatcher getPrefixMatcher() { return matcher; }
    public CompletionSorter getSorter() { return sorter; }
    public LookupElement getLookupElement() { return element; }
    public CompletionResult withLookupElement(LookupElement replacement) { return new CompletionResult(replacement, matcher, sorter); }
    public boolean isStartMatch() { return matcher.isStartMatch(element); }

    @Override public String toString() { return element.toString(); }
}
