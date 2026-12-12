package com.intellij.openapi.options.colors;

import com.intellij.openapi.editor.colors.TextAttributesKey;
import java.util.function.Supplier;

public final class AttributesDescriptor extends AbstractKeyDescriptor<TextAttributesKey> {
    public AttributesDescriptor(String displayName, TextAttributesKey key) {
        this(() -> displayName, key);
    }

    public AttributesDescriptor(Supplier<String> displayName, TextAttributesKey key) {
        super(displayName, key);
    }

    @Override public TextAttributesKey getKey() { return super.getKey(); }
}
