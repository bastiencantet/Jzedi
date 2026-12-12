package com.intellij.spellchecker.util;

import com.intellij.DynamicBundle;
import java.util.function.Supplier;

public final class SpellCheckerBundle extends DynamicBundle {
    public static final SpellCheckerBundle INSTANCE = new SpellCheckerBundle();

    private SpellCheckerBundle() { super("messages.SpellCheckerBundle"); }

    @Override protected ClassLoader supplementaryPropertiesLoader() {
        return potpourri.WindowPool.pluginCallerLoader();
    }

    public static String message(String key, Object... arguments) {
        return INSTANCE.getMessage(key, arguments);
    }

    public static Supplier<String> messagePointer(String key, Object... arguments) {
        return INSTANCE.getLazyMessage(key, arguments.clone());
    }
}
