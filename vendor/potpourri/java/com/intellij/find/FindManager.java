package com.intellij.find;

import com.intellij.openapi.project.Project;

/** Literal document search. Offsets and returned ranges use UTF-16. */
public class FindManager {
    public static FindManager getInstance(Project project) { return project.getService(FindManager.class); }
    public FindResult findString(CharSequence source, int offset, FindModel model) {
        if (model.isRegularExpressions()) throw new UnsupportedOperationException("Regex search is unavailable");
        String text = source.toString();
        String needle = model.getStringToFind();
        java.util.Objects.checkIndex(offset, text.length() + 1);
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
                    && (!model.isWholeWordsOnly() || ((at == 0 || !Character.isUnicodeIdentifierPart(text.codePointBefore(at)))
                    && (end == text.length() || !Character.isUnicodeIdentifierPart(text.codePointAt(end))))))
                return new FindResult(at, end, true);
            at += forward ? 1 : -1;
        }
        return new FindResult(0, 0, false);
    }
}
