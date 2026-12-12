package com.intellij.psi.tree;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

public final class TokenSet {
    public static final TokenSet EMPTY = new TokenSet(Set.of());

    private final Set<IElementType> types;

    private TokenSet(Set<IElementType> types) {
        this.types = Collections.unmodifiableSet(types);
    }

    public static TokenSet create(IElementType... types) {
        if (types.length == 0) return EMPTY;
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
