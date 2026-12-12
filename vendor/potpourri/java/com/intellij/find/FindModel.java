package com.intellij.find;

import com.intellij.openapi.util.UserDataHolderBase;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public class FindModel extends UserDataHolderBase implements Cloneable {
    @FunctionalInterface
    public interface FindModelObserver {
        void findModelChanged(FindModel model);
    }

    private final CopyOnWriteArrayList<FindModelObserver> observers = new CopyOnWriteArrayList<>();
    private String query = "", replacement = "";
    private boolean sensitive, words, regex, replace, multiline, preserveCase;
    private boolean forward = true;
    private int regexFlags;
    private Pattern cachedPattern;
    private boolean patternComputed;

    public String getStringToFind() { return query; }
    public boolean hasStringToFind() { return !query.isEmpty(); }
    public void setStringToFind(String value) {
        if (!query.equals(Objects.requireNonNull(value))) {
            query = value;
            changedPattern();
        }
    }

    public String getStringToReplace() { return replacement; }
    public void setStringToReplace(String value) {
        if (!replacement.equals(Objects.requireNonNull(value))) {
            replacement = value;
            refresh();
        }
    }

    public boolean isCaseSensitive() { return sensitive; }
    public void setCaseSensitive(boolean value) {
        if (sensitive != value) {
            sensitive = value;
            changedPattern();
        }
    }

    public boolean isWholeWordsOnly() { return words; }
    public void setWholeWordsOnly(boolean value) {
        if (words != value) { words = value; refresh(); }
    }

    public boolean isForward() { return forward; }
    public void setForward(boolean value) {
        if (forward != value) { forward = value; refresh(); }
    }

    public boolean isRegularExpressions() { return regex; }
    public void setRegularExpressions(boolean value) {
        if (regex != value) { regex = value; refresh(); }
    }

    public boolean isReplaceState() { return replace; }
    public void setReplaceState(boolean value) {
        if (replace != value) { replace = value; refresh(); }
    }

    public boolean isMultiline() { return multiline; }
    public void setMultiline(boolean value) {
        if (multiline != value) { multiline = value; refresh(); }
    }

    public boolean isPreserveCase() { return preserveCase; }
    public void setPreserveCase(boolean value) {
        if (preserveCase != value) { preserveCase = value; refresh(); }
    }

    public int getRegExpFlags() { return regexFlags; }
    public void setRegExpFlags(int value) {
        if (regexFlags != value) {
            regexFlags = value;
            changedPattern();
        }
    }

    public Pattern compileRegExp() {
        if (!patternComputed) {
            int flags = regexFlags != 0 ? regexFlags
                    : Pattern.MULTILINE | (sensitive ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            try {
                cachedPattern = Pattern.compile(query, flags);
            } catch (PatternSyntaxException invalid) {
                cachedPattern = null;
            }
            patternComputed = true;
        }
        return cachedPattern;
    }

    private void changedPattern() {
        patternComputed = false;
        refresh();
    }

    public void addObserver(FindModelObserver observer) { observers.addIfAbsent(Objects.requireNonNull(observer)); }
    public void removeObserver(FindModelObserver observer) { observers.remove(observer); }
    public void refresh() { observers.forEach(observer -> observer.findModelChanged(this)); }

    @Override public FindModel clone() {
        var copy = new FindModel();
        copy.copyFrom(this);
        return copy;
    }

    public void copyFrom(FindModel source) {
        if (equals(source)) return;
        query = source.query;
        replacement = source.replacement;
        sensitive = source.sensitive;
        words = source.words;
        regex = source.regex;
        replace = source.replace;
        multiline = source.multiline;
        preserveCase = source.preserveCase;
        forward = source.forward;
        regexFlags = source.regexFlags;
        changedPattern();
    }

    @Override public boolean equals(Object other) {
        return other instanceof FindModel model && sensitive == model.sensitive && words == model.words
                && regex == model.regex && replace == model.replace && multiline == model.multiline
                && preserveCase == model.preserveCase && forward == model.forward && regexFlags == model.regexFlags
                && query.equals(model.query) && replacement.equals(model.replacement);
    }

    @Override public int hashCode() {
        return Objects.hash(query, replacement, sensitive, words, regex, replace, multiline, preserveCase, forward, regexFlags);
    }
}
