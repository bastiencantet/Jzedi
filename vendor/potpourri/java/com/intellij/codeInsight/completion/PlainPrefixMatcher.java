package com.intellij.codeInsight.completion;

import com.intellij.openapi.util.text.StringUtil;

public class PlainPrefixMatcher extends PrefixMatcher {
    private final boolean prefixOnly;

    public PlainPrefixMatcher(String prefix) { this(prefix, false); }

    public PlainPrefixMatcher(String prefix, boolean prefixOnly) {
        super(prefix);
        this.prefixOnly = prefixOnly;
    }

    @Override public boolean isStartMatch(String value) { return StringUtil.startsWithIgnoreCase(value, myPrefix); }

    @Override public boolean prefixMatches(String value) {
        return prefixOnly ? isStartMatch(value) : StringUtil.containsIgnoreCase(value, myPrefix);
    }

    @Override public PrefixMatcher cloneWithPrefix(String prefix) { return new PlainPrefixMatcher(prefix, prefixOnly); }
}
