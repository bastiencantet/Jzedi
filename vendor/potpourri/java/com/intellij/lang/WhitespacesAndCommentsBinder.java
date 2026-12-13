package com.intellij.lang;

import com.intellij.psi.tree.IElementType;
import java.util.List;

@FunctionalInterface
public interface WhitespacesAndCommentsBinder {
    @FunctionalInterface
    interface TokenTextGetter {
        CharSequence get(int index);
    }

    interface RecursiveBinder extends WhitespacesAndCommentsBinder {}

    default boolean isRecursive() { return this instanceof RecursiveBinder; }

    int getEdgePosition(List<? extends IElementType> tokens, boolean atStreamEdge, TokenTextGetter text);
}
