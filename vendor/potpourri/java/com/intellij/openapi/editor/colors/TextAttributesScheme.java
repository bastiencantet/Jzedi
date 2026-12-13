package com.intellij.openapi.editor.colors;

import com.intellij.openapi.editor.markup.TextAttributes;

public interface TextAttributesScheme {
    TextAttributes getAttributes(TextAttributesKey key);
}
