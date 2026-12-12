package com.intellij.find;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import java.util.Locale;
import java.util.Objects;

/** Document search. Offsets and returned ranges use UTF-16. */
public class FindManager {
    private static final long REGEX_TIMEOUT_MS = 250;
    public static FindManager getInstance(Project project) { return project.getService(FindManager.class); }
    public FindResult findString(CharSequence source, int offset, FindModel model) {
        String text = source.toString();
        String needle = model.getStringToFind();
        Objects.checkIndex(offset, text.length() + 1);
        if (model.isRegularExpressions()) return findRegex(text, offset, model);
        boolean forward = model.isForward();
        int length = needle.length();
        int at = forward ? offset : offset - length;
        while (length > 0 && at >= 0 && at <= text.length() - length) {
            if (model.isCaseSensitive()) {
                at = forward ? text.indexOf(needle, at) : text.lastIndexOf(needle, at);
                if (at < 0) break;
            }
            int end = at + length;
            if ((model.isCaseSensitive() || text.regionMatches(true, at, needle, 0, length))
                    && (!model.isWholeWordsOnly() || wholeWord(text, at, end)))
                return new FindResult(at, end, true);
            at += forward ? 1 : -1;
        }
        return new FindResult(0, 0, false);
    }

    private static boolean wholeWord(String text, int start, int end) {
        return (start == 0 || !Character.isUnicodeIdentifierPart(text.codePointBefore(start)))
                && (end == text.length() || !Character.isUnicodeIdentifierPart(text.codePointAt(end)));
    }

    private static FindResult findRegex(String text, int offset, FindModel model) {
        var pattern = model.compileRegExp();
        if (!model.hasStringToFind() || pattern == null) return new FindResult(0, 0, false);
        var matcher = pattern.matcher(StringUtil.newBombedCharSequence(text, REGEX_TIMEOUT_MS));
        var last = new FindResult(0, 0, false);
        boolean forward = model.isForward();
        for (boolean found = forward ? matcher.find(offset) : matcher.find(); found; found = matcher.find()) {
            int start = matcher.start(), end = matcher.end();
            if (!forward && start >= offset) break;
            if ((!forward && end > offset) || (model.isWholeWordsOnly() && !wholeWord(text, start, end))) continue;
            last = new FindResult(start, end, true);
            if (forward) break;
        }
        return last;
    }

    public String getStringToReplace(String found, FindModel model, int offset, CharSequence source)
            throws MalformedReplacementStringException {
        Objects.requireNonNull(found);
        String replacement = model.getStringToReplace();
        if (!model.isRegularExpressions()) {
            if (!model.isPreserveCase() || found.isEmpty()) return replacement;
            if (found.equals(found.toUpperCase(Locale.ROOT))) return replacement.toUpperCase(Locale.ROOT);
            if (found.equals(found.toLowerCase(Locale.ROOT))) return replacement.toLowerCase(Locale.ROOT);
            return replacement;
        }
        var pattern = model.compileRegExp();
        if (pattern == null) throw new MalformedReplacementStringException("Invalid search pattern", null);
        var matcher = pattern.matcher(StringUtil.newBombedCharSequence(source, REGEX_TIMEOUT_MS));
        if (offset < 0 || offset > source.length() || !matcher.find(offset)
                || matcher.start() != offset || !found.equals(matcher.group())) return null;
        try {
            var replaced = new StringBuilder();
            matcher.appendReplacement(replaced, replacement);
            return replaced.substring(offset);
        } catch (IllegalArgumentException | IndexOutOfBoundsException error) {
            throw new MalformedReplacementStringException("Invalid replacement expression", error);
        }
    }

    public static class MalformedReplacementStringException extends Exception {
        public MalformedReplacementStringException(String message, Throwable cause) { super(message, cause); }
    }
}
