package com.intellij.execution.ui;

import com.intellij.execution.process.ProcessOutputType;
import com.intellij.execution.process.ProcessOutputTypes;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.colors.ColorKey;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.util.Key;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

public class ConsoleViewContentType {
    public static final ColorKey CONSOLE_BACKGROUND_KEY = ColorKey.createColorKey("CONSOLE_BACKGROUND_KEY");
    public static final TextAttributesKey LOG_DEBUG_OUTPUT_KEY = key("LOG_DEBUG_OUTPUT");
    public static final TextAttributesKey LOG_VERBOSE_OUTPUT_KEY = key("LOG_VERBOSE_OUTPUT");
    public static final TextAttributesKey LOG_INFO_OUTPUT_KEY = key("LOG_INFO_OUTPUT");
    public static final TextAttributesKey LOG_WARNING_OUTPUT_KEY = key("LOG_WARNING_OUTPUT");
    public static final TextAttributesKey LOG_ERROR_OUTPUT_KEY = key("LOG_ERROR_OUTPUT");
    public static final TextAttributesKey LOG_EXPIRED_ENTRY = key("LOG_EXPIRED_ENTRY");
    public static final TextAttributesKey NORMAL_OUTPUT_KEY = key("CONSOLE_NORMAL_OUTPUT");
    public static final TextAttributesKey ERROR_OUTPUT_KEY = key("CONSOLE_ERROR_OUTPUT");
    public static final TextAttributesKey USER_INPUT_KEY = key("CONSOLE_USER_INPUT");
    public static final TextAttributesKey SYSTEM_OUTPUT_KEY = key("CONSOLE_SYSTEM_OUTPUT");
    public static final ConsoleViewContentType LOG_DEBUG_OUTPUT = new ConsoleViewContentType("Debug", LOG_DEBUG_OUTPUT_KEY);
    public static final ConsoleViewContentType LOG_VERBOSE_OUTPUT = new ConsoleViewContentType("Verbose", LOG_VERBOSE_OUTPUT_KEY);
    public static final ConsoleViewContentType LOG_INFO_OUTPUT = new ConsoleViewContentType("Info", LOG_INFO_OUTPUT_KEY);
    public static final ConsoleViewContentType LOG_WARNING_OUTPUT = new ConsoleViewContentType("Warning", LOG_WARNING_OUTPUT_KEY);
    public static final ConsoleViewContentType LOG_ERROR_OUTPUT = new ConsoleViewContentType("Log error", LOG_ERROR_OUTPUT_KEY);
    public static final ConsoleViewContentType NORMAL_OUTPUT = new ConsoleViewContentType("Normal output", NORMAL_OUTPUT_KEY);
    public static final ConsoleViewContentType ERROR_OUTPUT = new ConsoleViewContentType("Error output", ERROR_OUTPUT_KEY);
    public static final ConsoleViewContentType SYSTEM_OUTPUT = new ConsoleViewContentType("System output", SYSTEM_OUTPUT_KEY);
    public static final ConsoleViewContentType USER_INPUT = new ConsoleViewContentType("User input", USER_INPUT_KEY);
    public static final ConsoleViewContentType[] OUTPUT_TYPES = {NORMAL_OUTPUT, ERROR_OUTPUT, SYSTEM_OUTPUT, USER_INPUT};

    private final String name;
    private final TextAttributes attributes;
    private final TextAttributesKey attributesKey;

    public ConsoleViewContentType(String name, TextAttributes attributes) {
        this.name = Objects.requireNonNull(name);
        this.attributes = Objects.requireNonNull(attributes);
        attributesKey = null;
    }
    public ConsoleViewContentType(String name, TextAttributesKey key) {
        this.name = Objects.requireNonNull(name);
        attributesKey = Objects.requireNonNull(key);
        attributes = null;
    }
    private static TextAttributesKey key(String name) { return TextAttributesKey.createTextAttributesKey(name); }

    public TextAttributes getAttributes() {
        if (attributesKey == null) return attributes;
        var themed = EditorColorsManager.getInstance().getGlobalScheme().getAttributes(attributesKey);
        return themed == null ? new TextAttributes() : themed;
    }

    public TextAttributesKey getAttributesKey() { return attributesKey; }
    public String getName() { return name; }
    @Override public String toString() { return name; }

    private static final class Registrations {
        final LinkedHashMap<Key<?>, ConsoleViewContentType> types = new LinkedHashMap<>();
    }
    private static Registrations registrations() {
        return ApplicationManager.getApplication().getService(Registrations.class);
    }

    public static ConsoleViewContentType registerNewConsoleViewType(Key<?> key, TextAttributesKey attributes) {
        var type = new ConsoleViewContentType(key.toString(), attributes);
        registerNewConsoleViewType(key, type);
        return type;
    }
    public static void registerNewConsoleViewType(Key<?> key, ConsoleViewContentType type) {
        var registrations = registrations();
        synchronized (registrations) { registrations.types.put(Objects.requireNonNull(key), Objects.requireNonNull(type)); }
    }
    public static ConsoleViewContentType getConsoleViewType(Key<?> key) {
        var registrations = ApplicationManager.getApplication().getServiceIfCreated(Registrations.class);
        if (registrations != null) {
            synchronized (registrations) {
                var mapped = registrations.types.get(key);
                if (mapped != null) return mapped;
            }
        }
        if (key == ProcessOutputTypes.STDERR || ProcessOutputType.isStderr(key)) return ERROR_OUTPUT;
        if (key == ProcessOutputTypes.SYSTEM) return SYSTEM_OUTPUT;
        return NORMAL_OUTPUT;
    }
    public static Collection<ConsoleViewContentType> getRegisteredTypes() {
        var registrations = registrations();
        synchronized (registrations) {
            var result = new LinkedHashSet<>(List.of(OUTPUT_TYPES));
            result.addAll(registrations.types.values());
            return List.copyOf(result);
        }
    }
}
