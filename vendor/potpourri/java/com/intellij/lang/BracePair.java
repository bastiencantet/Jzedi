package com.intellij.lang;

import com.intellij.psi.tree.IElementType;
import java.util.Objects;

public final class BracePair {
    private final IElementType left, right;
    private final boolean structural;
    public BracePair(IElementType left, IElementType right, boolean structural) {
        this.left = Objects.requireNonNull(left);
        this.right = Objects.requireNonNull(right);
        this.structural = structural;
    }
    public IElementType getLeftBraceType() { return left; }
    public IElementType getRightBraceType() { return right; }
    public boolean isStructural() { return structural; }
    @Override public String toString() { return left + " : " + right; }
}
