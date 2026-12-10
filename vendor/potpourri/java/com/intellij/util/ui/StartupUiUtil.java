package com.intellij.util.ui;

import java.awt.Font;
import javax.swing.UIManager;

public final class StartupUiUtil {
    private StartupUiUtil() {}

    public static Font getLabelFont() {
        var font = UIManager.getFont("Label.font");
        return font == null ? new Font(Font.DIALOG, Font.PLAIN, 12) : font;
    }
}
