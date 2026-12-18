package com.intellij.codeInsight.completion;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.openapi.progress.ProgressManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;

public abstract class PrefixMatcher {
    public static final PrefixMatcher ALWAYS_TRUE = new PlainPrefixMatcher("");
    protected final String myPrefix;

    protected PrefixMatcher(String prefix) { myPrefix = Objects.requireNonNull(prefix); }

    public boolean prefixMatches(LookupElement element) {
        for (String value : element.getAllLookupStrings()) {
            if (prefixMatches(value)) return true;
        }
        return false;
    }

    public boolean isStartMatch(LookupElement element) {
        for (String value : element.getAllLookupStrings()) {
            if (isStartMatch(value)) return true;
        }
        return false;
    }

    public boolean isStartMatch(String value) { return prefixMatches(value); }
    public abstract boolean prefixMatches(String value);
    public final String getPrefix() { return myPrefix; }
    public abstract PrefixMatcher cloneWithPrefix(String prefix);
    public int matchingDegree(String value) { return 0; }

    public LinkedHashSet<String> sortMatching(Collection<String> values) {
        ProgressManager.checkCanceled();
        if (myPrefix.isEmpty()) return new LinkedHashSet<>(values);
        var matches = new ArrayList<String>();
        for (String value : values) {
            ProgressManager.checkCanceled();
            if (prefixMatches(value)) matches.add(value);
        }
        matches.sort(String.CASE_INSENSITIVE_ORDER);
        var sorted = new LinkedHashSet<String>();
        for (String value : matches) {
            if (isStartMatch(value)) sorted.add(value);
        }
        sorted.addAll(matches);
        return sorted;
    }
}
