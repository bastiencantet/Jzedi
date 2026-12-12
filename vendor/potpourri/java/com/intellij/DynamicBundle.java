package com.intellij;

import java.util.Locale;
import java.util.ResourceBundle;

public class DynamicBundle extends AbstractBundle {
    public DynamicBundle(String name) { super(name); }
    public DynamicBundle(Class<?> owner, String name) { super(owner, name); }

    public final ResourceBundle getResourceBundle(String name, ClassLoader loader) {
        return getResourceBundle(loader, name);
    }

    public static ResourceBundle getResourceBundle(ClassLoader loader, String name) {
        return getResourceBundle(loader, name, getLocale());
    }

    public static ResourceBundle getResourceBundle(ClassLoader loader, String name, Locale locale) {
        return resolveBundle(loader, locale, name);
    }

    public static Locale getLocale() { return Locale.getDefault(); }
}
