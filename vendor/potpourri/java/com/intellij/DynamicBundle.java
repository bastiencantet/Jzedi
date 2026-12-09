package com.intellij;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.function.Supplier;

public class DynamicBundle {
    private final ResourceBundle bundle;
    public DynamicBundle(String name) { bundle = ResourceBundle.getBundle(name, Locale.getDefault(), getClass().getClassLoader()); }
    public DynamicBundle(Class<?> owner, String name) {
        bundle = ResourceBundle.getBundle(name, Locale.getDefault(), owner.getClassLoader());
    }
    public String getMessage(String key, Object... args) {
        String pattern = bundle.getString(key);
        return args.length == 0 ? pattern : MessageFormat.format(pattern, args);
    }
    public Supplier<String> getLazyMessage(String key, Object... args) {
        return () -> getMessage(key, args);
    }
}
