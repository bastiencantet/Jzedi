package com.intellij.formatting;

public abstract class Wrap {
    public abstract void ignoreParentWraps();
    public static Wrap createWrap(int code, boolean first) { return createWrap(WrapType.byLegacyRepresentation(code), first); }
    public static Wrap createWrap(WrapType type, boolean first) { return createChildWrap(null, type, first); }
    public static Wrap createChildWrap(Wrap parent, WrapType type, boolean first) { return new Value(parent, type, first); }
    static final class Value extends Wrap {
        Wrap parent;
        final WrapType type;
        final boolean first;
        Value(Wrap parent, WrapType type, boolean first) { this.parent = parent; this.type = type; this.first = first; }
        @Override public void ignoreParentWraps() { parent = null; }
    }
}
