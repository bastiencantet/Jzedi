package com.intellij.application.options.colors;

import com.intellij.openapi.editor.colors.*;

public class ColorAndFontOptions {
    private EditorColorsScheme scheme;
    public ColorAndFontOptions() { reset(); }
    public void reset() { scheme = EditorColorsManager.getInstance().getGlobalScheme(); }
    public EditorColorsScheme selectScheme(String name) {
        return scheme.getName().equals(name) ? scheme : null;
    }
}
