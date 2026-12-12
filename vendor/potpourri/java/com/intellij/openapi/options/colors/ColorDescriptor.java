package com.intellij.openapi.options.colors;

import com.intellij.openapi.editor.colors.ColorKey;
import java.util.Objects;
import java.util.function.Supplier;

public final class ColorDescriptor extends AbstractKeyDescriptor<ColorKey> {
    public static final ColorDescriptor[] EMPTY_ARRAY = new ColorDescriptor[0];

    public enum Kind {
        BACKGROUND, FOREGROUND, BACKGROUND_WITH_TRANSPARENCY, FOREGROUND_WITH_TRANSPARENCY;

        public boolean isBackground() { return this == BACKGROUND || this == BACKGROUND_WITH_TRANSPARENCY; }
        public boolean isForeground() { return !isBackground(); }
        public boolean isWithTransparency() {
            return this == BACKGROUND_WITH_TRANSPARENCY || this == FOREGROUND_WITH_TRANSPARENCY;
        }
    }

    private final Kind kind;

    public ColorDescriptor(String displayName, ColorKey key, Kind kind) {
        this(() -> displayName, key, kind);
    }

    public ColorDescriptor(Supplier<String> displayName, ColorKey key, Kind kind) {
        super(displayName, key);
        this.kind = Objects.requireNonNull(kind);
    }

    public Kind getKind() { return kind; }
    @Override public ColorKey getKey() { return super.getKey(); }
}
