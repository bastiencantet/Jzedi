package com.intellij.reference;

import java.lang.ref.Reference;
import java.util.function.Supplier;

public class SoftReference<T> extends java.lang.ref.SoftReference<T> implements Supplier<T> {
    public SoftReference(T value) { super(value); }

    public static <T> T dereference(Reference<T> reference) { return reference == null ? null : reference.get(); }
    public static <T> T deref(Supplier<T> reference) { return reference == null ? null : reference.get(); }
}
