package com.intellij.util.execution;

import com.intellij.util.Function;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.StringJoiner;
import java.util.StringTokenizer;

public final class ParametersListUtil {
    public static final Function<String, List<String>> DEFAULT_LINE_PARSER = value -> parse(value, true);
    public static final Function<List<String>, String> DEFAULT_LINE_JOINER = values -> String.join(" ", values);
    public static final Function<String, List<String>> COLON_LINE_PARSER = value -> {
        var result = new ArrayList<String>();
        var tokens = new StringTokenizer(value, ";");
        while (tokens.hasMoreTokens()) result.add(tokens.nextToken());
        return result;
    };
    public static final Function<List<String>, String> COLON_LINE_JOINER = values -> String.join(";", values);

    public static String join(List<? extends CharSequence> parameters) {
        return join(parameters, ParametersListUtil::escape);
    }

    public static <T extends CharSequence> String join(List<? extends T> parameters,
            Function<? super T, ? extends CharSequence> escapeFunction) {
        var joined = new StringJoiner(" ");
        for (var parameter : parameters) joined.add(escapeFunction.fun(parameter));
        return joined.toString();
    }

    public static String join(String... parameters) { return join(Arrays.asList(parameters)); }
    public static String[] parseToArray(String input) { return parse(input).toArray(String[]::new); }
    public static List<String> parse(String input) { return parse(input, false); }
    public static List<String> parse(String input, boolean keepQuotes) { return parse(input, keepQuotes, false); }
    public static List<String> parse(String input, boolean keepQuotes, boolean supportSingleQuotes) {
        return parse(input, keepQuotes, supportSingleQuotes, false);
    }

    public static List<String> parse(String input, boolean keepQuotes, boolean singleQuotes, boolean keepEmptyParameters) {
        String text = keepEmptyParameters ? input : input.trim();
        var result = new ArrayList<String>();
        if (text.isEmpty()) return result;
        var token = new StringBuilder();
        char quote = 0;
        boolean quotedToken = false;
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            if (isQuote(current, quote, singleQuotes)) {
                quote = quote == 0 ? current : 0;
                quotedToken = true;
                if (keepQuotes) token.append(current);
            } else if (quote == 0 && Character.isWhitespace(current)) {
                if (keepEmptyParameters || quotedToken || !token.isEmpty()) {
                    result.add(token.toString());
                    token.setLength(0);
                    quotedToken = false;
                }
            } else if (current == '\\' && i + 1 < text.length() && isQuote(text.charAt(i + 1), quote, singleQuotes)) {
                if (keepQuotes) token.append(current);
                token.append(text.charAt(++i));
            } else {
                token.append(current);
            }
        }
        if (keepEmptyParameters || quotedToken || !token.isEmpty()) result.add(token.toString());
        return result;
    }

    private static boolean isQuote(char value, char open, boolean singleQuotes) {
        return open != 0 ? value == open : value == '"' || singleQuotes && value == '\'';
    }

    public static String escape(CharSequence argument) {
        String value = argument.toString();
        String escaped = value.replace("\"", "\\\"");
        if (!value.isEmpty() && value.indexOf('|') < 0 && value.chars().noneMatch(Character::isWhitespace)) return escaped;
        int unquotedTail = escaped.length();
        while (unquotedTail > 0 && escaped.charAt(unquotedTail - 1) == '\\') unquotedTail--;
        return '"' + escaped.substring(0, unquotedTail) + '"' + escaped.substring(unquotedTail);
    }
}
