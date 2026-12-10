package com.intellij;

import java.util.Locale;

public class DynamicBundle extends AbstractBundle {
    public DynamicBundle(String name) { super(name); }
    public DynamicBundle(Class<?> owner, String name) { super(owner, name); }

    public static Locale getLocale() { return Locale.getDefault(); }
}
