package com.intellij.ui.filterField;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public abstract class SearchQueryParserBase {
    private static final String COMMA = ",";
    private Set<String> words = Set.of();

    public SearchQueryParserBase() {}

    public final Set<String> getWords() {
        return words;
    }

    protected final void addWords(String word) {
        Objects.requireNonNull(word, "word");
        var updated = new LinkedHashSet<>(words);
        updated.add(word);
        words = updated;
    }

    protected abstract void handleAttribute(String attribute, String value);

    protected abstract Set<String> getAttributes();

    public final void parse(String query) {
        var tokens = splitQuery(Objects.requireNonNull(query, "query"));
        int index = 0;
        while (index < tokens.size()) {
            String token = tokens.get(index++);
            if (!getAttributes().contains(token) || index == tokens.size()) {
                addWords(token);
                continue;
            }

            // The first value is implicit. Further values require a comma.
            boolean expectingValue = true;
            while (index < tokens.size()) {
                String value = tokens.get(index);
                if (COMMA.equals(value)) {
                    expectingValue = true;
                } else if (expectingValue) {
                    handleAttribute(token, value);
                    expectingValue = false;
                } else {
                    break;
                }
                index++;
            }
        }
    }

    private static List<String> splitQuery(String query) {
        var tokens = new ArrayList<String>();
        int index = 0;
        while (index < query.length()) {
            int start = index++;
            char first = query.charAt(start);
            switch (first) {
                case ' ' -> { }
                case ',' -> tokens.add(COMMA);
                case '"' -> {
                    int end = query.indexOf('"', index);
                    if (end < 0) return tokens;
                    tokens.add(query.substring(index, end));
                    index = end + 1;
                }
                default -> {
                    while (index < query.length()) {
                        char next = query.charAt(index);
                        if (next == ' ' || next == ',') break;
                        index++;
                        if (next == ':') break;
                    }
                    tokens.add(query.substring(start, index));
                }
            }
        }
        return tokens;
    }
}
