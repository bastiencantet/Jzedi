package com.intellij.ui.border;

import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.border.TitledBorder;

public class IdeaTitledBorder extends TitledBorder {
    public IdeaTitledBorder(String title, boolean separator, Insets padding) {
        super(BorderFactory.createCompoundBorder(
            separator ? BorderFactory.createMatteBorder(1, 0, 0, 0, separatorColor()) : null,
            padding == null ? null : BorderFactory.createEmptyBorder(
                padding.top, padding.left, padding.bottom, padding.right)), title);
    }

    private static java.awt.Color separatorColor() {
        var color = javax.swing.UIManager.getColor("Separator.foreground");
        return color == null ? java.awt.Color.GRAY : color;
    }
}
