package com.intellij.openapi.editor.colors;

import java.awt.Color;
import javax.swing.UIManager;

public abstract class EditorColorsManager {
    private static final EditorColorsManager INSTANCE = new EditorColorsManager() {};
    public static EditorColorsManager getInstance() { return INSTANCE; }
    private final EditorColorsScheme scheme = new EditorColorsScheme() {
        public String getName() { return "Swing"; }
        public Color getDefaultForeground() { return UIManager.getColor("TextArea.foreground"); }
        public Color getDefaultBackground() { return UIManager.getColor("TextArea.background"); }
    };
    public EditorColorsScheme getGlobalScheme() { return scheme; }
}
