package com.intellij.openapi.util.text;

import com.intellij.openapi.progress.ProcessCanceledException;
import java.util.concurrent.TimeUnit;

public final class StringUtil {
    public static String escapeToRegexp(String literal) { return java.util.regex.Pattern.quote(literal); }

    private StringUtil() {}

    public static String notNullize(String text) { return Strings.notNullize(text); }

    public static String nullize(String text) { return Strings.nullize(text); }
    public static String nullize(String text, String sentinel) { return Strings.nullize(text, sentinel); }
    public static String nullize(String text, boolean spaces) { return Strings.nullize(text, spaces); }

    public static String notNullize(String text, String defaultValue) {
        return Strings.notNullize(text, defaultValue);
    }

    public static CharSequence newBombedCharSequence(CharSequence sequence, long timeoutMs) {
        if (sequence == null) throw new IllegalArgumentException("Expected a sequence");
        return new TimedSequence(sequence, System.nanoTime(), TimeUnit.MILLISECONDS.toNanos(timeoutMs));
    }

    /** A character view which delegates periodic cancellation to its caller. */
    public abstract static class BombedCharSequence implements CharSequence {
        private final CharSequence text;
        private int accesses;
        private boolean defused;

        protected BombedCharSequence(CharSequence text) {
            if (text == null) throw new IllegalArgumentException("Expected a sequence");
            this.text = text;
        }

        protected abstract void checkCanceled();

        protected void check() {
            if (!defused && (++accesses & 1023) == 0) checkCanceled();
        }

        public final void defuse() { defused = true; }

        @Override public int length() {
            check();
            return text.length();
        }

        @Override public char charAt(int index) {
            check();
            return text.charAt(index);
        }

        @Override public CharSequence subSequence(int start, int end) {
            check();
            var root = this instanceof BombedSlice slice ? slice.root : this;
            return new BombedSlice(text.subSequence(start, end), root);
        }

        @Override public String toString() {
            check();
            return text.toString();
        }
    }

    private static final class BombedSlice extends BombedCharSequence {
        private final BombedCharSequence root;

        BombedSlice(CharSequence text, BombedCharSequence root) {
            super(text);
            this.root = root;
        }

        @Override protected void check() { root.check(); }
        @Override protected void checkCanceled() { root.checkCanceled(); }
    }

    private record TimedSequence(CharSequence delegate, long startedAt, long budget) implements CharSequence {
        private void checkDeadline() {
            if (System.nanoTime() - startedAt >= budget) throw new ProcessCanceledException();
        }

        @Override public int length() {
            checkDeadline();
            return delegate.length();
        }

        @Override public char charAt(int index) {
            checkDeadline();
            return delegate.charAt(index);
        }

        @Override public CharSequence subSequence(int start, int end) {
            checkDeadline();
            return new TimedSequence(delegate.subSequence(start, end), startedAt, budget);
        }

        @Override public String toString() {
            checkDeadline();
            return delegate.toString();
        }
    }

    public static boolean equals(CharSequence left, CharSequence right) { return equal(left, right, false); }
    public static boolean equalsIgnoreCase(CharSequence left, CharSequence right) { return equal(left, right, true); }

    public static boolean equal(CharSequence left, CharSequence right, boolean ignoreCase) {
        if (left == right) return true;
        if (left == null || right == null || left.length() != right.length()) return false;
        String text = left.toString();
        return ignoreCase ? text.equalsIgnoreCase(right.toString()) : text.contentEquals(right);
    }

    public static int stringHashCodeInsensitive(CharSequence text) {
        return Strings.stringHashCodeInsensitive(text);
    }

    public static int stringHashCodeInsensitive(CharSequence text, int start, int end) {
        return Strings.stringHashCodeInsensitive(text, start, end);
    }

    public static int stringHashCodeInsensitive(CharSequence text, int start, int end, int prefixHash) {
        return Strings.stringHashCodeInsensitive(text, start, end, prefixHash);
    }

    public static int stringHashCodeInsensitive(char[] text, int start, int end) {
        return Strings.stringHashCodeInsensitive(text, start, end);
    }

    public static boolean isQuotedString(String text) {
        if (text == null) throw new IllegalArgumentException("Expected a string");
        if (text.length() < 2) return false;
        char quote = text.charAt(0);
        return (quote == '\'' || quote == '"') && text.charAt(text.length() - 1) == quote;
    }

    public static String unquoteString(String text) {
        return isQuotedString(text) ? text.substring(1, text.length() - 1) : text;
    }

    public static String defaultIfEmpty(String value, String defaultValue) {
        return isEmpty(value) ? defaultValue : value;
    }

    public static boolean isNotEmpty(String text) { return Strings.isNotEmpty(text); }
    public static boolean isEmpty(String text) { return Strings.isEmpty(text); }

    public static String toLowerCase(String text) { return text.toLowerCase(java.util.Locale.ROOT); }

    public static String trim(String text) { return text == null ? null : text.trim(); }

    public static boolean isEmptyOrSpaces(String text) { return isEmptyOrSpaces((CharSequence) text); }
    public static boolean isEmptyOrSpaces(CharSequence text) {
        return text == null || text.chars().allMatch(character -> character <= ' ');
    }

    public static boolean startsWith(CharSequence text, CharSequence prefix) {
        int length = prefix.length();
        if (length > text.length()) return false;
        for (int index = 0; index < length; index++) {
            if (text.charAt(index) != prefix.charAt(index)) return false;
        }
        return true;
    }

    public static boolean startsWithChar(CharSequence text, char prefix) {
        return text != null && !text.isEmpty() && text.charAt(0) == prefix;
    }

    public static boolean endsWithChar(CharSequence text, char suffix) {
        return text != null && !text.isEmpty() && text.charAt(text.length() - 1) == suffix;
    }

    public static int countChars(CharSequence text, char character) {
        int count = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == character) count++;
        }
        return count;
    }

    public static String repeatSymbol(char symbol, int count) {
        if (count > 1048576) throw new IllegalArgumentException("Repeated text exceeds bridge limits");
        return String.valueOf(symbol).repeat(count);
    }

    public static String convertLineSeparators(String text) { return convertLineSeparators(text, "\n"); }
    public static String convertLineSeparators(String text, String separator) {
        return text.replace("\r\n", "\n").replace('\r', '\n').replace("\n", separator);
    }

    public static java.util.List<String> splitHonorQuotes(String text, char delimiter) {
        if (text == null) throw new IllegalArgumentException("Expected text to split");
        var fields = new java.util.ArrayList<String>();
        int start = 0;
        char quote = 0;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quote == 0 && ch == delimiter) {
                if (start < i) fields.add(text.substring(start, i));
                start = i + 1;
                continue;
            }
            if (!escaped && (ch == '"' || ch == '\'') && (quote == 0 || quote == ch)) {
                quote = quote == 0 ? ch : 0;
            }
            escaped = ch == '\\' && !escaped;
        }
        if (start < text.length()) fields.add(text.substring(start));
        return java.util.List.copyOf(fields);
    }

    public static String[] splitByLines(String text, boolean excludeEmptyStrings) {
        var lines = text.split("\\r\\n|\\r|\\n", -1);
        return excludeEmptyStrings ? java.util.Arrays.stream(lines).filter(line -> !line.isEmpty()).toArray(String[]::new) : lines;
    }

    public static String escapeXmlEntities(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    public static String capitalize(String text) {
        if (text == null || text.isEmpty()) return text;
        int first = text.codePointAt(0);
        int upper = Character.toUpperCase(first);
        if (first == upper) return text;
        return Character.toString(upper) + text.substring(Character.charCount(first));
    }

    public static String shortenTextWithEllipsis(String text, int limit, int tail) {
        if (limit < 0 || tail < 0) throw new IllegalArgumentException("Invalid text bounds");
        if (text.length() <= limit) return text;
        String ellipsis = "...";
        if (limit <= ellipsis.length()) return ellipsis.substring(0, limit);
        int suffix = Math.min(tail, limit - ellipsis.length());
        int prefix = limit - ellipsis.length() - suffix;
        int suffixStart = text.length() - suffix;
        if (prefix > 0 && Character.isHighSurrogate(text.charAt(prefix - 1))) prefix--;
        if (suffix > 0 && Character.isLowSurrogate(text.charAt(suffixStart))) suffixStart++;
        return text.substring(0, prefix) + ellipsis + text.substring(suffixStart);
    }

    public static String trimMiddle(String text, int limit) {
        if (text == null) throw new IllegalArgumentException("Expected a string");
        if (text.length() <= limit) return text;
        int tail = limit >> 1;
        int head = limit - tail - 1;
        assert head >= 0;
        return text.substring(0, head) + "\u2026" + text.substring(text.length() - tail);
    }

    public static String trimLeading(String text) { return text.stripLeading(); }
    public static String trimTrailing(String text) { return text.stripTrailing(); }
    public static String trimLeading(String text, char character) {
        int first = 0;
        while (first < text.length() && text.charAt(first) == character) first++;
        return text.substring(first);
    }

    public static String trimTrailing(String text, char character) {
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == character) end--;
        return text.substring(0, end);
    }
    public static String trimStart(String text, String prefix) {
        return text.startsWith(prefix) ? text.substring(prefix.length()) : text;
    }
    public static String trimEnd(String text, String suffix) {
        return text.endsWith(suffix) ? text.substring(0, text.length() - suffix.length()) : text;
    }
}
