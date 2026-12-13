package com.intellij.psi.impl.source;

import com.intellij.util.CharTable;
import java.util.HashMap;
import java.util.Objects;

/** Intern short lexemes within one file, without retaining its source or using the JVM string pool. */
public class CharTableImpl implements CharTable {
    private static final int CAPACITY = 4096;
    private static final int MAX_LENGTH = 40;
    private final HashMap<String, String> tokens = new HashMap<>();

    @Override public CharSequence intern(CharSequence text) {
        return intern(text, 0, text.length());
    }

    @Override public CharSequence intern(CharSequence text, int start, int end) {
        Objects.checkFromToIndex(start, end, text.length());
        return doIntern(text.subSequence(start, end));
    }

    public synchronized CharSequence doIntern(CharSequence text) {
        String token = text.toString();
        if (token.length() > MAX_LENGTH) return token;
        var found = tokens.get(token);
        if (found != null) return found;
        if (tokens.size() < CAPACITY) tokens.put(token, token);
        return token;
    }
}
