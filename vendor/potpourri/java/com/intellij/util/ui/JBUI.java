package com.intellij.util.ui;

import com.intellij.ui.JBColor;
import com.intellij.ui.scale.JBUIScale;
import java.awt.Color;
import javax.swing.BorderFactory;
import javax.swing.border.Border;

public final class JBUI {
    private JBUI() {}

    public static int scale(int size) { return JBUIScale.scale(size); }
    public static JBDimension size(int size) { return size(size, size); }
    public static JBDimension size(int width, int height) { return new JBDimension(width, height); }
    public static JBInsets insets(int size) { return new JBInsets(size); }
    public static JBInsets insets(int top, int left, int bottom, int right) {
        return new JBInsets(top, left, bottom, right);
    }
    public static JBInsets insetsTop(int top) { return insets(top, 0, 0, 0); }
    public static JBInsets insetsBottom(int bottom) { return insets(0, 0, bottom, 0); }
    public static JBInsets insetsRight(int right) { return insets(0, 0, 0, right); }
    public static JBInsets emptyInsets() { return insets(0); }

    public static final class Fonts {
        private Fonts() {}

        public static JBFont label() { return JBFont.label(); }
        public static JBFont label(float size) { return label().deriveFont(size); }
    }

    public static final class CurrentTheme {
        private CurrentTheme() {}

        public interface ContextHelp {
            Color FOREGROUND = JBColor.namedColor("Label.infoForeground", 0x787878, 0x8c8c8c);
        }

        public static final class CustomFrameDecorations {
            private CustomFrameDecorations() {}

            public static Color separatorForeground() {
                Color color = javax.swing.UIManager.getColor("Separator.foreground");
                return color == null ? Color.GRAY : color;
            }
        }
    }

    public static final class Borders {
        private Borders() {}

        public static JBEmptyBorder empty() { return new JBEmptyBorder(0); }
        public static Border empty(int size) { return new JBEmptyBorder(size); }
        public static JBEmptyBorder empty(int vertical, int horizontal) {
            return new JBEmptyBorder(vertical, horizontal);
        }
        public static JBEmptyBorder empty(int top, int left, int bottom, int right) {
            return new JBEmptyBorder(top, left, bottom, right);
        }
        public static JBEmptyBorder emptyTop(int value) { return empty(value, 0, 0, 0); }
        public static JBEmptyBorder emptyBottom(int value) { return empty(0, 0, value, 0); }
        public static JBEmptyBorder emptyLeft(int value) { return empty(0, value, 0, 0); }
        public static JBEmptyBorder emptyRight(int value) { return empty(0, 0, 0, value); }

        public static Border customLine(Color color) { return customLine(color, 1); }

        public static Border customLine(Color color, int thickness) {
            return customLine(color, thickness, thickness, thickness, thickness);
        }

        public static Border customLine(Color color, int top, int left, int bottom, int right) {
            return BorderFactory.createMatteBorder(top, left, bottom, right, color);
        }
    }
}
