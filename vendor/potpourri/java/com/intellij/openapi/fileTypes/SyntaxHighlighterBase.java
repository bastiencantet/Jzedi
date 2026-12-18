package com.intellij.openapi.fileTypes;

import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;

public abstract class SyntaxHighlighterBase implements SyntaxHighlighter {
    protected static final TextAttributesKey[] EMPTY = TextAttributesKey.EMPTY_ARRAY;

    public static TextAttributesKey[] pack(TextAttributesKey key) {
        return key == null ? EMPTY : new TextAttributesKey[]{key};
    }

    public static TextAttributesKey[] pack(TextAttributesKey first, TextAttributesKey second) {
        if (first == null) return pack(second);
        if (second == null) return pack(first);
        return new TextAttributesKey[]{first, second};
    }

    public static TextAttributesKey[] pack(TextAttributesKey[] keys, TextAttributesKey tail) {
        return pack(keys, tail, null);
    }

    public static TextAttributesKey[] pack(TextAttributesKey head, TextAttributesKey[] keys) {
        Objects.requireNonNull(keys);
        if (head == null) return keys;
        var result = new TextAttributesKey[keys.length + 1];
        result[0] = head;
        System.arraycopy(keys, 0, result, 1, keys.length);
        return result;
    }

    public static TextAttributesKey[] pack(TextAttributesKey[] keys, TextAttributesKey first, TextAttributesKey second) {
        Objects.requireNonNull(keys);
        var tail = pack(first, second);
        if (tail.length == 0) return keys;
        var result = Arrays.copyOf(keys, keys.length + tail.length);
        System.arraycopy(tail, 0, result, keys.length, tail.length);
        return result;
    }

    public static void fillMap(Map<? super IElementType, ? super TextAttributesKey> map, TokenSet tokens, TextAttributesKey key) {
        fillMap(map, key, tokens.getTypes());
    }

    protected static void fillMap(Map<? super IElementType, ? super TextAttributesKey> map,
                                  TextAttributesKey key, IElementType... tokens) {
        for (var token : tokens) map.put(token, key);
    }

    protected static void safeMap(Map<IElementType, TextAttributesKey> map, TokenSet tokens, TextAttributesKey key) {
        for (var token : tokens.getTypes()) safeMap(map, token, key);
    }

    protected static void safeMap(Map<IElementType, TextAttributesKey> map, IElementType token, TextAttributesKey key) {
        Objects.requireNonNull(token);
        var previous = map.put(token, Objects.requireNonNull(key));
        if (previous != null && !previous.equals(key))
            com.intellij.openapi.diagnostic.Logger.getInstance(SyntaxHighlighterBase.class)
                    .error("Conflicting syntax attributes for " + token + ": " + previous + " and " + key);
    }
}
