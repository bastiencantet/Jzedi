package com.intellij.util.text;

public abstract class ImmutableCharSequence implements CharSequence {
    public static CharSequence asImmutable(CharSequence source) {
        return source instanceof ImmutableCharSequence ? source : source.toString();
    }

    public abstract ImmutableCharSequence concat(CharSequence text);
    public abstract ImmutableCharSequence insert(int index, CharSequence text);
    public abstract ImmutableCharSequence delete(int start, int end);
    public abstract ImmutableCharSequence subtext(int start, int end);
    public abstract ImmutableCharSequence replace(int start, int end, CharSequence text);
    @Override public abstract String toString();
}
