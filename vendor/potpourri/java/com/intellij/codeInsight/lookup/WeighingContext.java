package com.intellij.codeInsight.lookup;

import com.intellij.codeInsight.completion.PrefixMatcher;

public interface WeighingContext {
    String itemPattern(LookupElement element);
    PrefixMatcher itemMatcher(LookupElement element);
}
