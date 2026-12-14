package com.intellij.util.ui;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.ui.ComponentUtil;
import com.intellij.ui.JBColor;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.Border;

public final class UIUtil {
    public static final Color TRANSPARENT_COLOR = new Color(0, true);
    private UIUtil() {}

    public static Color makeTransparent(Color foreground, Color background, double opacity) {
        return new Color(blend(foreground.getRed(), background.getRed(), opacity),
                blend(foreground.getGreen(), background.getGreen(), opacity),
                blend(foreground.getBlue(), background.getBlue(), opacity));
    }

    private static int blend(int front, int back, double opacity) {
        return Math.max(0, Math.min(255, (int)(back * (1 - opacity) + front * opacity)));
    }

    public static Color getTextFieldForeground() { return UIManager.getColor("TextField.foreground"); }

    public static Color getPanelBackground() { return JBColor.background(); }
    public static Color getTableGridColor() { return UIManager.getColor("Table.gridColor"); }
    public static Color getTableBackground() { return JBUI.CurrentTheme.Table.BACKGROUND; }
    public static Color getTableForeground() { return JBUI.CurrentTheme.Table.FOREGROUND; }
    public static Color getTableSelectionBackground(boolean focused) {
        return JBUI.CurrentTheme.Table.Selection.background(focused);
    }
    public static Color getTableSelectionForeground(boolean focused) {
        return JBUI.CurrentTheme.Table.Selection.foreground(focused);
    }
    public static Color getTableBackground(boolean selected, boolean focused) {
        return JBUI.CurrentTheme.Table.background(selected, focused);
    }
    public static Color getTableForeground(boolean selected, boolean focused) {
        return JBUI.CurrentTheme.Table.foreground(selected, focused);
    }
    public static Color getTableBackground(boolean selected) { return getTableBackground(selected, true); }
    public static Color getTableForeground(boolean selected) { return getTableForeground(selected, true); }
    public static Color getTableSelectionBackground() { return getTableSelectionBackground(true); }
    public static Color getTableSelectionForeground() { return getTableSelectionForeground(true); }
    public static Font getLabelFont() { return StartupUiUtil.getLabelFont(); }
    public static Font getListFont() {
        Font font = UIManager.getFont("List.font");
        return font != null ? font : getLabelFont();
    }
    public static Color getTreeBackground() { return JBColor.namedColor("Tree.background", JBColor.background()); }
    public static Color getListBackground() { return JBColor.namedColor("List.background", JBColor.background()); }
    public static Color getLabelForeground() { return JBColor.foreground(); }
    public static Color getActiveTextColor() { return getLabelForeground(); }
    public static Color getLabelDisabledForeground() { return JBColor.namedColor("Label.disabledForeground", JBColor.GRAY); }
    public static Color getContextHelpForeground() { return getLabelDisabledForeground(); }
    public static Color getErrorForeground() { return JBColor.namedColor("Label.errorForeground", JBColor.RED); }
    public static Color getLabelSuccessForeground() { return JBColor.namedColor("Label.successForeground", JBColor.GREEN); }
    public static Icon getErrorIcon() { return UIManager.getIcon("OptionPane.errorIcon"); }
    public static void setCursor(Component component, Cursor cursor) { component.setCursor(cursor); }
    public static boolean isShowing(Component component) { return isShowing(component, true); }
    public static boolean isShowing(Component component, boolean acceptHeadless) {
        return ComponentUtil.isShowing(component, acceptHeadless);
    }
    public static void markAsShowing(JComponent component, boolean showing) {
        ComponentUtil.markAsShowing(component, showing);
    }
    public static void drawImage(java.awt.Graphics graphics, java.awt.Image image, int x, int y,
                                 java.awt.image.ImageObserver observer) {
        StartupUiUtil.drawImage(graphics, image, x, y, observer);
    }

    public static Font getFontWithFallbackIfNeeded(Font font, String text) {
        java.util.Objects.requireNonNull(font);
        java.util.Objects.requireNonNull(text);
        return !com.intellij.openapi.util.SystemInfo.isMac && font.canDisplayUpTo(text) >= 0
                ? getFontWithFallback(font) : font;
    }

    public static javax.swing.plaf.FontUIResource getFontWithFallback(Font font) {
        java.util.Objects.requireNonNull(font);
        if (!com.intellij.openapi.util.SystemInfo.isMac) {
            font = javax.swing.text.StyleContext.getDefaultStyleContext()
                    .getFont(font.getFamily(), font.getStyle(), font.getSize())
                    .deriveFont(font.getSize2D());
        }
        return font instanceof javax.swing.plaf.FontUIResource resource
                ? resource : new javax.swing.plaf.FontUIResource(font);
    }

    public static String getCssFontDeclaration(Font font, Color foreground, Color background, String selector) {
        var family = font.getFamily().replace("\\", "\\\\").replace("'", "\\27 ")
                .replace("<", "\\3c ").replace(">", "\\3e ");
        var target = selector == null || selector.isBlank() ? "body" : selector.replace("<", "\\3c ").replace(">", "\\3e ");
        var style = new StringBuilder("<style>").append(target).append(" {font-family: '").append(family)
                .append("'; font-size: ").append(font.getSize()).append("pt;");
        if (font.isBold()) style.append(" font-weight: bold;");
        if (font.isItalic()) style.append(" font-style: italic;");
        if (foreground != null) style.append(" color: #").append(com.intellij.ui.ColorUtil.toHex(foreground)).append(';');
        if (background != null) style.append(" background-color: #").append(com.intellij.ui.ColorUtil.toHex(background)).append(';');
        return style.append("}</style>").toString();
    }

    public static <T extends JComponent> T findComponentOfType(JComponent root, Class<T> type) {
        if (root == null || type.isInstance(root)) return type.cast(root);
        for (Component child : root.getComponents()) {
            if (child instanceof JComponent component) {
                T match = findComponentOfType(component, type);
                if (match != null) return match;
            }
        }
        return null;
    }

    public static <T extends JComponent> List<T> findComponentsOfType(JComponent root, Class<? extends T> type) {
        var result = new ArrayList<T>();
        collectComponents(root, type, result);
        return result;
    }

    private static <T extends JComponent> void collectComponents(JComponent root, Class<? extends T> type, List<T> result) {
        if (root == null) return;
        if (type.isInstance(root)) result.add(type.cast(root));
        for (Component child : root.getComponents()) {
            if (child instanceof JComponent component) collectComponents(component, type, result);
        }
    }

    public static void addBorder(JComponent component, Border border) {
        component.setBorder(javax.swing.BorderFactory.createCompoundBorder(component.getBorder(), border));
    }

    public static void setEnabled(Component component, boolean enabled, boolean recursively) {
        component.setEnabled(enabled);
        if (recursively && component instanceof Container container) {
            for (var child : container.getComponents()) setEnabled(child, enabled, true);
        }
    }

    public static void invokeLaterIfNeeded(Runnable task) {
        if (SwingUtilities.isEventDispatchThread()) task.run();
        else ApplicationManager.getApplication().invokeLater(task);
    }
}
