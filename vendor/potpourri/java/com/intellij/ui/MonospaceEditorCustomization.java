package com.intellij.ui;

import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.ex.EditorEx;
import java.awt.Font;

public final class MonospaceEditorCustomization implements EditorCustomization {
    private static final EditorCustomization INSTANCE = new MonospaceEditorCustomization();

    public static EditorCustomization getInstance() { return INSTANCE; }

    @Override public void customize(EditorEx editor) {
        var scheme = EditorColorsManager.getInstance().getGlobalScheme();
        editor.setColorsScheme(scheme);
        var component = editor.getContentComponent();
        var font = component.getFont();
        if (font == null) font = scheme.getFont(com.intellij.openapi.editor.colors.EditorFontType.PLAIN);
        component.setFont(new Font(Font.MONOSPACED, font.getStyle(), font.getSize()).deriveFont(font.getSize2D()));
    }
}
