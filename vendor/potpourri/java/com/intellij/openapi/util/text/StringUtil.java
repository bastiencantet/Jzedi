package com.intellij.openapi.util.text;

import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.util.Function;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

public final class StringUtil {
    private static final Pattern TRIMMED_LINES = Pattern.compile(" *(?:\r\n|\r|\n)+ *");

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

    public static String join(Collection<String> values, String separator) {
        var result = new StringBuilder();
        join(values, separator, result);
        return result.toString();
    }

    public static void join(Collection<String> values, String separator, StringBuilder result) {
        var joined = new StringJoiner(separator);
        for (String value : values) {
            if (value != null) joined.add(value);
        }
        result.append(joined);
    }

    public static String join(Iterable<?> values, String separator) {
        var joined = new StringJoiner(separator);
        for (Object value : values) joined.add(String.valueOf(value));
        return joined.toString();
    }

    public static <T> String join(T[] values, Function<? super T, String> transform, String separator) {
        return join(Arrays.asList(values), transform, separator);
    }

    public static <T> String join(Collection<? extends T> values, Function<? super T, String> transform, String separator) {
        return join((Iterable<? extends T>) values, transform, separator);
    }

    public static <T> String join(Iterable<? extends T> values, Function<? super T, ? extends CharSequence> transform,
                                  String separator) {
        var result = new StringBuilder();
        join(values, transform, separator, result);
        return result.toString();
    }

    public static <T> void join(Iterable<? extends T> values, Function<? super T, ? extends CharSequence> transform,
                               String separator, StringBuilder result) {
        var joined = new StringJoiner(separator);
        for (T value : values) {
            var mapped = transform.fun(value);
            if (!Strings.isEmpty(mapped)) joined.add(mapped);
        }
        result.append(joined);
    }

    public static String join(String... values) {
        return values.length == 1 ? values[0] : join(values, "");
    }

    public static String join(String[] values, int start, int end, String separator) {
        var joined = new StringJoiner(separator);
        for (int i = start; i < end; i++) joined.add(values[i]);
        return joined.toString();
    }

    public static String join(int[] values, String separator) {
        var joined = new StringJoiner(separator);
        for (int value : values) joined.add(Integer.toString(value));
        return joined.toString();
    }

    public static List<String> split(String text, String separator) {
        return split(text, separator, true, true);
    }

    public static List<String> split(String text, String separator, boolean excludeSeparator) {
        return split(text, separator, excludeSeparator, true);
    }

    public static List<String> split(String text, String separator, boolean excludeSeparator, boolean excludeEmpty) {
        // String's subsequences are themselves strings.
        @SuppressWarnings("unchecked")
        List<String> result = (List<String>) (List<?>) split((CharSequence) text, separator, excludeSeparator, excludeEmpty);
        return result;
    }

    public static List<CharSequence> split(CharSequence text, CharSequence separator) {
        return split(text, separator, true, true);
    }

    public static List<CharSequence> split(CharSequence text, CharSequence separator,
                                           boolean excludeSeparator, boolean excludeEmpty) {
        if (separator.length() == 0) return List.of(text);
        var parts = new ArrayList<CharSequence>();
        int start = 0;
        for (int match; (match = indexOf(text, separator, start)) >= 0; ) {
            int after = match + separator.length();
            int end = excludeSeparator ? match : after;
            if (start != end || !excludeEmpty) parts.add(text.subSequence(start, end));
            start = after;
        }
        if (start != text.length() || !excludeEmpty) parts.add(text.subSequence(start, text.length()));
        return List.copyOf(parts);
    }

    public static String escapeStringCharacters(String text) {
        var result = new StringBuilder(text.length());
        escapeStringCharacters(text.length(), text, result);
        return result.toString();
    }

    public static void escapeStringCharacters(int length, String text, StringBuilder result) {
        appendEscapedString(length, text, '"', result);
    }

    private static void appendEscapedString(int length, String text, char quote, StringBuilder result) {
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\b' -> result.append("\\b");
                case '\t' -> result.append("\\t");
                case '\n' -> result.append("\\n");
                case '\f' -> result.append("\\f");
                case '\r' -> result.append("\\r");
                default -> {
                    if (c == '\\' || c == quote) result.append('\\').append(c);
                    else if (!isPrintableUnicode(c)) {
                        result.append("\\u");
                        for (int shift = 12; shift >= 0; shift -= 4) {
                            result.append("0123456789ABCDEF".charAt(c >> shift & 15));
                        }
                    } else result.append(c);
                }
            }
        }
    }

    public static boolean isPrintableUnicode(char c) {
        return switch (Character.getType(c)) {
            case Character.UNASSIGNED, Character.CONTROL, Character.FORMAT, Character.PRIVATE_USE,
                    Character.SURROGATE, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> false;
            default -> c < 0xFE00 || c > 0xFE0F;
        };
    }

    public static String unescapeStringCharacters(String text) {
        var result = new StringBuilder(text.length());
        unescapeStringCharacters(text.length(), text, result);
        return result.toString();
    }

    public static void unescapeStringCharacters(int length, String text, StringBuilder result) {
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            if (c != '\\' || i + 1 == length) {
                result.append(c);
                continue;
            }
            c = text.charAt(++i);
            switch (c) {
                case 'b' -> result.append('\b');
                case 't' -> result.append('\t');
                case 'n' -> result.append('\n');
                case 'f' -> result.append('\f');
                case 'r' -> result.append('\r');
                case 'u' -> {
                    int code = readUnicodeEscape(text, i + 1, length);
                    if (code < 0) result.append("\\u");
                    else {
                        result.append((char) code);
                        i += 4;
                    }
                }
                default -> {
                    if (!isOctalDigit(c)) {
                        result.append(c);
                        continue;
                    }
                    int value = c - '0';
                    int end = Math.min(length, i + (c <= '3' ? 3 : 2));
                    while (i + 1 < end && isOctalDigit(text.charAt(i + 1))) {
                        value = value * 8 + text.charAt(++i) - '0';
                    }
                    result.append((char) value);
                }
            }
        }
    }

    private static int readUnicodeEscape(String text, int start, int length) {
        if (length - start < 4) return -1;
        try {
            return Integer.parseInt(text, start, start + 4, 16);
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    public static String repeat(String text, int count) {
        if ((long) text.length() * count > 1048576) {
            throw new IllegalArgumentException("Repeated text exceeds bridge limits");
        }
        return text.repeat(count);
    }

    public static String replace(String text, String target, String replacement, boolean ignoreCase) {
        if (!ignoreCase || target.isEmpty()) return text.isEmpty() ? text : text.replace(target, replacement);
        var result = new StringBuilder(text.length());
        int from = 0;
        for (int found; (found = indexOfIgnoreCase(text, target, from)) >= 0; ) {
            result.append(text, from, found).append(replacement);
            from = found + target.length();
        }
        return from == 0 ? text : result.append(text, from, text.length()).toString();
    }

    public static String toUpperCase(String text) {
        return text == null ? null : text.toUpperCase(Locale.ENGLISH);
    }

    public static boolean endsWith(CharSequence text, CharSequence suffix) {
        int start = text.length() - suffix.length();
        return start >= 0 && startsWith(text, start, suffix);
    }

    public static boolean startsWith(CharSequence text, int start, CharSequence prefix) {
        if (start < 0 || start > text.length() - prefix.length()) return false;
        for (int i = 0; i < prefix.length(); i++) {
            if (text.charAt(start + i) != prefix.charAt(i)) return false;
        }
        return true;
    }

    public static boolean startsWithIgnoreCase(String text, int start, String prefix) {
        return text.regionMatches(true, start, prefix, 0, prefix.length());
    }

    public static boolean endsWithIgnoreCase(String text, String suffix) {
        return startsWithIgnoreCase(text, text.length() - suffix.length(), suffix);
    }

    public static int indexOfIgnoreCase(String text, String target, int start) {
        if (target.isEmpty()) return Math.min(Math.max(0, start), text.length());
        for (int i = Math.max(0, start); i <= text.length() - target.length(); i++) {
            if (startsWithIgnoreCase(text, i, target)) return i;
        }
        return -1;
    }

    public static boolean containsIgnoreCase(String text, String target) {
        return indexOfIgnoreCase(text, target, 0) >= 0;
    }

    public static boolean contains(CharSequence text, CharSequence target) {
        return indexOf(text, target, 0) >= 0;
    }

    public static int indexOf(CharSequence text, CharSequence target, int start) {
        if (text instanceof String s && target instanceof String t) return s.indexOf(t, start);
        if (target.length() == 0) return Math.min(Math.max(0, start), text.length());
        for (int i = Math.max(0, start); i <= text.length() - target.length(); i++) {
            if (startsWith(text, i, target)) return i;
        }
        return -1;
    }

    public static int indexOf(CharSequence text, char target, int start) {
        for (int i = Math.max(0, start); i < text.length(); i++) {
            if (text.charAt(i) == target) return i;
        }
        return -1;
    }

    public static int lastIndexOf(CharSequence text, char target, int start, int end) {
        for (int i = Math.min(text.length(), end) - 1; i >= Math.max(0, start); i--) {
            if (text.charAt(i) == target) return i;
        }
        return -1;
    }

    public static int indexOfAny(String text, String targets) {
        for (int i = 0; i < text.length(); i++) {
            if (targets.indexOf(text.charAt(i)) >= 0) return i;
        }
        return -1;
    }

    public static boolean containsAnyChar(String text, String targets) {
        return indexOfAny(text, targets) >= 0;
    }

    public static boolean containsChar(String text, char target) {
        return text.indexOf(target) >= 0;
    }

    public static boolean isWhiteSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n';
    }

    public static boolean isLineBreak(char c) {
        return c == '\n' || c == '\r';
    }

    public static int countNewLines(CharSequence text) {
        return countChars(text, '\n');
    }

    public static boolean containsLineBreak(CharSequence text) {
        for (int i = 0; i < text.length(); i++) {
            if (isLineBreak(text.charAt(i))) return true;
        }
        return false;
    }

    public static boolean containsWhitespaces(CharSequence text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isWhitespace(text.charAt(i))) return true;
        }
        return false;
    }

    public static int getLineBreakCount(CharSequence text) {
        int result = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\r' || c == '\n' && (i == 0 || text.charAt(i - 1) != '\r')) result++;
        }
        return result;
    }

    private static boolean isWhitespaceOrTab(char c) { return c == ' ' || c == '\t'; }

    private static boolean isWhitespaceTabOrNewLine(char c) {
        return isWhitespaceOrTab(c) || c == '\n';
    }

    public static int skipWhitespaceForward(CharSequence text, int start) {
        while (start < text.length() && isWhitespaceOrTab(text.charAt(start))) start++;
        return start;
    }

    public static int skipWhitespaceBackward(CharSequence text, int end) {
        while (end > 0 && isWhitespaceOrTab(text.charAt(end - 1))) end--;
        return end;
    }

    public static int skipWhitespaceOrNewLineForward(CharSequence text, int start) {
        while (start < text.length() && isWhitespaceTabOrNewLine(text.charAt(start))) start++;
        return start;
    }

    public static int skipWhitespaceOrNewLineBackward(CharSequence text, int end) {
        while (end > 0 && isWhitespaceTabOrNewLine(text.charAt(end - 1))) end--;
        return end;
    }

    public static boolean isHexDigit(char c) {
        return isDecimalDigit(c) || c >= 'A' && c <= 'F' || c >= 'a' && c <= 'f';
    }

    public static boolean isOctalDigit(char c) {
        return c >= '0' && c <= '7';
    }

    public static boolean isJavaIdentifier(String text) {
        if (text.isEmpty() || !Character.isJavaIdentifierStart(text.codePointAt(0))) return false;
        return text.codePoints().skip(1).allMatch(Character::isJavaIdentifierPart);
    }

    public static int parseInt(String text, int defaultValue) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException invalid) {
            return defaultValue;
        }
    }

    public static long parseLong(String text, long defaultValue) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException invalid) {
            return defaultValue;
        }
    }

    public static String first(String text, int length, boolean appendEllipsis) {
        return text.length() <= length ? text : text.substring(0, length) + (appendEllipsis ? "..." : "");
    }

    public static String trimEnd(String text, char suffix) {
        return endsWithChar(text, suffix) ? text.substring(0, text.length() - 1) : text;
    }

    public static String trimEnd(String text, String suffix, boolean ignoreCase) {
        return (ignoreCase ? endsWithIgnoreCase(text, suffix) : text.endsWith(suffix))
                ? text.substring(0, text.length() - suffix.length()) : text;
    }

    public static String unquoteString(String text, char quote) {
        return text.length() > 1 && text.charAt(0) == quote && text.charAt(text.length() - 1) == quote
                ? text.substring(1, text.length() - 1) : text;
    }

    public static String wrapWithDoubleQuote(String text) {
        return '"' + text + '"';
    }

    public static String escapeMnemonics(String text) {
        return text.replace("&", "&&").replace("_", "__");
    }

    public static String substringBefore(String text, String separator) {
        int index = text.indexOf(separator);
        return index < 0 ? null : text.substring(0, index);
    }

    public static String substringAfter(String text, String separator) {
        return suffixAfter(text, separator, text.indexOf(separator));
    }

    public static String substringAfterLast(String text, String separator) {
        return suffixAfter(text, separator, text.lastIndexOf(separator));
    }

    private static String suffixAfter(String text, String separator, int index) {
        return index < 0 ? null : text.substring(index + separator.length());
    }

    public static int compare(String first, String second, boolean ignoreCase) {
        if (first == second) return 0;
        if (first == null) return -1;
        if (second == null) return 1;
        return ignoreCase ? first.compareToIgnoreCase(second) : first.compareTo(second);
    }

    public static int commonPrefixLength(CharSequence first, CharSequence second, boolean ignoreCase) {
        int common = 0;
        int max = Math.min(first.length(), second.length());
        while (common < max && compareChars(first.charAt(common), second.charAt(common), ignoreCase)) common++;
        return common;
    }

    private static boolean compareChars(char first, char second, boolean ignoreCase) {
        if (first == second) return true;
        if (!ignoreCase) return false;
        char left = Character.toUpperCase(first);
        char right = Character.toUpperCase(second);
        return left == right || Character.toLowerCase(left) == Character.toLowerCase(right);
    }

    public static String commonPrefix(String first, String second) {
        return first.substring(0, commonPrefixLength(first, second, false));
    }

    public static String[] splitByLines(String text) {
        return TRIMMED_LINES.split(text);
    }

    public static String[] splitByLinesKeepSeparators(String text) {
        if (text.isEmpty()) return new String[]{""};
        var lines = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            if (!isLineBreak(text.charAt(i))) continue;
            if (text.charAt(i) == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
            lines.add(text.substring(start, i + 1));
            start = i + 1;
        }
        if (start < text.length()) lines.add(text.substring(start));
        return lines.toArray(String[]::new);
    }

    public static String shortenTextWithEllipsis(String text, int limit, int tail, boolean useEllipsisSymbol) {
        if (text.length() <= limit) return text;
        String marker = useEllipsisSymbol ? "\u2026" : "...";
        int head = limit - tail - marker.length();
        assert head >= 0;
        return text.substring(0, head) + marker + text.substring(text.length() - tail);
    }

    // BEGIN GENERATED API ADAPTERS
    public static int commonPrefixLength(CharSequence first, CharSequence second) {
        return commonPrefixLength(first, second, false);
    }

    public static String decapitalize(String text) {
        return java.beans.Introspector.decapitalize(text);
    }

    public static boolean isDecimalDigit(char c) {
        return Strings.isDecimalDigit(c);
    }

    public static boolean isEmpty(CharSequence text) {
        return Strings.isEmpty(text);
    }

    public static String join(String[] values, String separator) {
        return join(values, 0, values.length, separator);
    }

    public static String replace(String text, String target, String replacement) {
        return replace(text, target, replacement, false);
    }

    public static String replaceIgnoreCase(String text, String target, String replacement) {
        return replace(text, target, replacement, true);
    }

    public static boolean startsWithIgnoreCase(String text, String prefix) {
        return startsWithIgnoreCase(text, 0, prefix);
    }

    public static char toUpperCase(char c) {
        return Character.toUpperCase(c);
    }
    // END GENERATED API ADAPTERS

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
                .replace("\"", "&quot;").replace("'", "&#39;");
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

    public static int naturalCompare(String first, String second) { return NaturalComparator.compare(first, second); }
    public static int commonSuffixLength(CharSequence first, CharSequence second) {
        int count = 0;
        while (count < Math.min(first.length(), second.length())
                && first.charAt(first.length() - count - 1) == second.charAt(second.length() - count - 1)) count++;
        return count;
    }
    public static int countChars(CharSequence text, char c, int start, boolean consecutive) {
        return countChars(text, c, start, text.length(), consecutive);
    }
    public static int countChars(CharSequence text, char c, int start, int end, boolean consecutive) {
        int count = 0;
        for (int i = start; i < end; i++) {
            if (text.charAt(i) == c) count++;
            else if (consecutive) break;
        }
        return count;
    }
    public static boolean endsWithLineBreak(CharSequence text) {
        if (text.isEmpty()) return false;
        char c = text.charAt(text.length() - 1);
        return c == '\n' || c == '\r';
    }
    public static boolean startsWithWhitespace(String text) {
        return !text.isEmpty() && Character.isWhitespace(text.charAt(0));
    }
    public static String collapseWhiteSpace(CharSequence text) {
        var result = new StringBuilder(text.length());
        boolean space = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean next = Character.isWhitespace(c);
            if (!next || !space) result.append(next ? ' ' : c);
            space = next;
        }
        return result.toString();
    }
    public static boolean equalsIgnoreWhitespaces(CharSequence a, CharSequence b) {
        if (a == null || b == null) return a == b;
        int left = 0, right = 0;
        while (true) {
            while (left < a.length() && Character.isWhitespace(a.charAt(left))) left++;
            while (right < b.length() && Character.isWhitespace(b.charAt(right))) right++;
            if (left == a.length() || right == b.length()) return left == a.length() && right == b.length();
            if (a.charAt(left++) != b.charAt(right++)) return false;
        }
    }
    public static boolean isJavaIdentifierStart(char value) { return Character.isJavaIdentifierStart(value); }
    public static boolean isJavaIdentifierPart(char value) { return Character.isJavaIdentifierPart(value); }
    public static boolean isJavaIdentifier(CharSequence value, int start, int end) {
        return isJavaIdentifier(value.subSequence(start, end).toString());
    }
    public static boolean isNumeric(CharSequence text) {
        return text != null && !text.isEmpty() && text.codePoints().allMatch(Character::isDigit);
    }
    public static boolean hasUpperCaseChar(String text) { return text.codePoints().anyMatch(Character::isUpperCase); }
    public static boolean hasLowerCaseChar(String text) { return text.codePoints().anyMatch(Character::isLowerCase); }
    public static boolean containsAlphaCharacters(String text) { return text.codePoints().anyMatch(Character::isLetter); }
    public static boolean isCapitalized(String text) { return !text.isEmpty() && Character.isUpperCase(text.codePointAt(0)); }
    public static String toHexString(byte[] data) { return java.util.HexFormat.of().formatHex(data); }
    public static String escapeLineBreak(String text) { return text.replace("\n", "\\n").replace("\r", "\\r"); }
    public static String escapeBackSlashes(String text) { return escapeChar(text, '\\'); }
    public static String unescapeBackSlashes(String text) { return unescapeChar(text, '\\'); }
    public static String escapeQuotes(String text) { return escapeChar(text, '"'); }
    public static void escapeQuotes(StringBuilder text) { escapeChar(text, '"'); }
    public static String escapeChar(String text, char c) { return text.replace(String.valueOf(c), "\\" + c); }
    public static void escapeChar(StringBuilder text, char c) {
        String result = escapeChar(text.toString(), c);
        text.replace(0, text.length(), result);
    }
    public static String escapeChars(String text, char... chars) {
        var result = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            for (char c : chars) if (value == c) { result.append('\\'); break; }
            result.append(value);
        }
        return result.toString();
    }
    public static String unescapeChar(String text, char c) { return text.replace("\\" + c, String.valueOf(c)); }
    public static String unescapeXml(String text) { return unescapeXmlEntities(text); }
    public static String unescapeXmlEntities(String text) {
        if (text == null || text.indexOf('&') < 0) return text;
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&");
    }
}
