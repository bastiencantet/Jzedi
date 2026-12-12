package com.intellij.psi.tree;

import com.intellij.psi.TokenType;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

public final class TokenSet {
    public static final TokenSet EMPTY = new TokenSet(Set.of());
    public static final TokenSet WHITE_SPACE = new TokenSet(Set.of(TokenType.WHITE_SPACE));

    private final Set<IElementType> types;

    private TokenSet(Set<IElementType> types) {
        this.types = Collections.unmodifiableSet(types);
    }

    public static TokenSet create(IElementType... types) {
        if (types.length == 0) return EMPTY;
        if (types.length == 1 && types[0] == TokenType.WHITE_SPACE) return WHITE_SPACE;
        var result = new LinkedHashSet<IElementType>();
        Collections.addAll(result, types);
        result.remove(null);
        return result.isEmpty() ? EMPTY : new TokenSet(result);
    }

    public static TokenSet orSet(TokenSet... sets) {
        var result = new LinkedHashSet<IElementType>();
        for (TokenSet set : sets) result.addAll(set.types);
        return result.isEmpty() ? EMPTY : new TokenSet(result);
    }

    public boolean contains(IElementType type) {
        return type != null && types.contains(type);
    }

    public IElementType[] getTypes() {
        return types.toArray(IElementType[]::new);
    }
}
