package com.intellij.formatting;

public abstract class Indent {
    public static final class Type {
        private final String name;
        private Type(String name) { this.name = name; }
        @Override public String toString() { return name; }
        public static final Type SPACES = new Type("SPACES");
        public static final Type NONE = new Type("NONE");
        public static final Type LABEL = new Type("LABEL");
        public static final Type NORMAL = new Type("NORMAL");
        public static final Type CONTINUATION = new Type("CONTINUATION");
        public static final Type CONTINUATION_WITHOUT_FIRST = new Type("CONTINUATION_WITHOUT_FIRST");
        public static final Type OUTDENT_NORMAL = new Type("OUTDENT_NORMAL");
        public static final Type OUTDENT_SPACES = new Type("OUTDENT_SPACES");
    }
    public abstract Type getType();
    static final class Value extends Indent {
        final Type type;
        final int spaces;
        final boolean absolute, relative, smart, enforce;
        Value(Type type, int spaces, boolean absolute, boolean relative, boolean smart, boolean enforce) {
            this.type = type;
            this.spaces = spaces;
            this.absolute = absolute;
            this.relative = relative;
            this.smart = smart;
            this.enforce = enforce;
        }
        @Override public Type getType() { return type; }
    }
    public static Indent getIndent(Type type, int spaces, boolean absolute, boolean relative) {
        return new Value(type, spaces, absolute, relative, false, false);
    }
    public static Indent getIndent(Type type, boolean absolute, boolean relative) { return getIndent(type, 0, absolute, relative); }
    public static Indent getSmartIndent(Type type) { return getSmartIndent(type, false); }
    public static Indent getSmartIndent(Type type, boolean relative) { return new Value(type, 0, false, relative, true, false); }
    public static Indent getIndentEnforcedToChildrenToBeRelativeToMe(Type type, int spaces) {
        return new Value(type, spaces, false, false, false, true);
    }
    public static Indent getIndentEnforcedToChildrenToBeRelativeToMe() { return getIndentEnforcedToChildrenToBeRelativeToMe(Type.NONE, 0); }
    public static Indent getAbsoluteNoneIndent() { return getIndent(Type.NONE, true, false); }
    public static Indent getAbsoluteLabelIndent() { return getIndent(Type.LABEL, true, false); }
    public static Indent getLabelIndent() { return getIndent(Type.LABEL, false, false); }
    public static Indent getNoneIndent() { return getIndent(Type.NONE, false, false); }
    public static Indent getNormalIndent() { return getNormalIndent(false); }
    public static Indent getNormalIndent(boolean relative) { return getIndent(Type.NORMAL, false, relative); }
    public static Indent getContinuationIndent() { return getContinuationIndent(false); }
    public static Indent getContinuationIndent(boolean relative) { return getIndent(Type.CONTINUATION, false, relative); }
    public static Indent getContinuationWithoutFirstIndent() { return getContinuationWithoutFirstIndent(false); }
    public static Indent getContinuationWithoutFirstIndent(boolean relative) {
        return getIndent(Type.CONTINUATION_WITHOUT_FIRST, false, relative);
    }
    public static Indent getSpaceIndent(int spaces) { return getSpaceIndent(spaces, false); }
    public static Indent getSpaceIndent(int spaces, boolean relative) { return getIndent(Type.SPACES, spaces, false, relative); }
}
