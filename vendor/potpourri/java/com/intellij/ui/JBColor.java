package com.intellij.ui;

import java.awt.Color;
import java.util.Objects;
import java.util.function.Supplier;
import javax.swing.UIManager;

/** The worker resolves the current Swing palette at construction time. */
public class JBColor extends Color {
    public static final JBColor BLACK = new JBColor(Color.BLACK, Color.WHITE);
    public static final JBColor WHITE = new JBColor(Color.WHITE, Color.BLACK);
    public static final JBColor RED = new JBColor(Color.RED, Color.RED.brighter());
    public static final JBColor BLUE = new JBColor(Color.BLUE, new Color(0x609fff));
    public static final JBColor GREEN = new JBColor(Color.GREEN.darker(), Color.GREEN);
    public static final JBColor YELLOW = new JBColor(Color.YELLOW.darker(), Color.YELLOW);
    public static final JBColor ORANGE = new JBColor(Color.ORANGE.darker(), Color.ORANGE);
    public static final JBColor GRAY = new JBColor(Color.GRAY, Color.GRAY);
    public static final JBColor LIGHT_GRAY = new JBColor(Color.LIGHT_GRAY, Color.DARK_GRAY);
    public static final JBColor DARK_GRAY = new JBColor(Color.DARK_GRAY, Color.LIGHT_GRAY);

    public static final JBColor PINK = new JBColor(Color.PINK, Color.PINK.darker());
    public static final JBColor red = RED, green = GREEN, blue = BLUE, yellow = YELLOW,
        orange = ORANGE, gray = GRAY, darkGray = DARK_GRAY, lightGray = LIGHT_GRAY,
        black = BLACK, white = WHITE, pink = PINK;
    public static final JBColor CYAN = new JBColor(Color.CYAN, new Color(0, 137, 137)), cyan = CYAN;
    public static final JBColor MAGENTA = new JBColor(Color.MAGENTA, new Color(151, 118, 169)), magenta = MAGENTA;
    public static final Color PanelBackground = background();
    public static final Color PanelForeground = namedColor("Panel.foreground", BLACK);

    public JBColor(int light, int dark) { this(new Color(light), new Color(dark)); }
    public JBColor(Color light, Color dark) { super((isBright() ? light : dark).getRGB(), true); }

    public static JBColor lazy(Supplier<? extends Color> supplier) {
        Objects.requireNonNull(supplier);
        return new JBColor(0, 0) {
            @Override
            public int getRGB() { return supplier.get().getRGB(); }

            @Override
            public int hashCode() { return getRGB(); }
        };
    }

    public static boolean isBright() {
        Color background = UIManager.getColor("Panel.background");
        return background == null || 299 * background.getRed() + 587 * background.getGreen()
            + 114 * background.getBlue() >= 128000;
    }

    public static JBColor namedColorOrNull(String key) {
        Color value = UIManager.getColor(key);
        return value == null ? null : new JBColor(value, value);
    }
    public static JBColor namedColor(String key) { return namedColor(key, new Color(0, true)); }
    public static JBColor namedColor(String key, int light, int dark) {
        return namedColor(key, new JBColor(light, dark));
    }
    public static JBColor namedColor(String key, int rgb) { return namedColor(key, rgb, rgb); }
    public static JBColor namedColor(String key, Color fallback) {
        Color value = UIManager.getColor(key);
        if (value == null) value = fallback;
        return new JBColor(value, value);
    }
    public static Color border() { return namedColor("Borders.color", 0xc0c0c0, 0x323232); }

    public static Color foreground() { return namedColor("Label.foreground", BLACK); }
    public static Color background() { return namedColor("Panel.background", WHITE); }
}
