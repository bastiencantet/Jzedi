package com.intellij.openapi.actionSystem;

import java.util.Arrays;
import java.util.Collection;
import java.util.Objects;
import javax.swing.KeyStroke;

public final class CustomShortcutSet implements ShortcutSet {
    public static final CustomShortcutSet EMPTY = new CustomShortcutSet(Shortcut.EMPTY_ARRAY);

    private final Shortcut[] shortcuts;

    public CustomShortcutSet(KeyStroke stroke) { this(new KeyboardShortcut(stroke, null)); }

    public CustomShortcutSet(Shortcut... shortcuts) {
        this.shortcuts = shortcuts.clone();
        for (Shortcut shortcut : this.shortcuts) Objects.requireNonNull(shortcut);
    }

    public CustomShortcutSet(Integer... keys) {
        this(Arrays.stream(keys)
                .map(key -> new KeyboardShortcut(KeyStroke.getKeyStroke(key, 0), null))
                .toArray(Shortcut[]::new));
    }

    public static CustomShortcutSet fromString(String... shortcuts) { return fromStrings(Arrays.asList(shortcuts)); }

    public static CustomShortcutSet fromStrings(Collection<String> shortcuts) {
        return new CustomShortcutSet(shortcuts.stream().map(KeyboardShortcut::fromString).toArray(Shortcut[]::new));
    }

    @Override public Shortcut[] getShortcuts() { return shortcuts.clone(); }
    public boolean hasShortcuts() { return shortcuts.length > 0; }
}
