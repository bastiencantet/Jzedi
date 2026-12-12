package com.intellij.ui;

import com.intellij.ui.border.IdeaTitledBorder;
import java.awt.Color;
import java.awt.Insets;
import java.awt.Font;
import javax.swing.BorderFactory;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.border.TitledBorder;

public final class IdeBorderFactory {
    private static final int LEFT = 1, TOP = 2, RIGHT = 4, BOTTOM = 8;

    private IdeBorderFactory() {}

    public static Border createBorder(int sides) {
        var foreground = UIManager.getColor("Separator.foreground");
        var color = foreground == null ? Color.GRAY : foreground;
        return new ColoredSideBorder((sides & TOP) != 0 ? color : null,
                                     (sides & LEFT) != 0 ? color : null,
                                     (sides & BOTTOM) != 0 ? color : null,
                                     (sides & RIGHT) != 0 ? color : null, 1);
    }

    public static TitledBorder createTitledBorder(String title) {
        return BorderFactory.createTitledBorder(title);
    }

    public static IdeaTitledBorder createTitledBorder(String title, boolean separator) {
        return createTitledBorder(title, separator, new Insets(7, 0, 10, 0));
    }

    public static final class PlainSmallWithoutIndent {
        private PlainSmallWithoutIndent() {}

        public static TitledBorder createTitledBorder(Border border, String title, int justification,
                                                       int position, Font font, Color color) {
            return IdeBorderFactory.createTitledBorder(title, false);
        }
    }

    public static IdeaTitledBorder createTitledBorder(String title, boolean separator, Insets padding) {
        return new IdeaTitledBorder(title, separator, padding);
    }
}
