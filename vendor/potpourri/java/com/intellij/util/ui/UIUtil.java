package com.intellij.util.ui;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.ui.JBColor;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.Border;

public final class UIUtil {
    public static final Color TRANSPARENT_COLOR = new Color(0, true);
    private UIUtil() {}

    public static Color getTreeBackground() { return JBColor.namedColor("Tree.background", JBColor.background()); }
    public static Color getLabelForeground() { return JBColor.foreground(); }
    public static Color getActiveTextColor() { return getLabelForeground(); }
    public static Color getLabelDisabledForeground() { return JBColor.namedColor("Label.disabledForeground", JBColor.GRAY); }
    public static Color getContextHelpForeground() { return getLabelDisabledForeground(); }
    public static Color getErrorForeground() { return JBColor.namedColor("Label.errorForeground", JBColor.RED); }
    public static Color getLabelSuccessForeground() { return JBColor.namedColor("Label.successForeground", JBColor.GREEN); }
    public static Icon getErrorIcon() { return UIManager.getIcon("OptionPane.errorIcon"); }
    public static void setCursor(Component component, Cursor cursor) { component.setCursor(cursor); }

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
