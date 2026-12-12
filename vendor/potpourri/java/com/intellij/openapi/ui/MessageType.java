package com.intellij.openapi.ui;

import com.intellij.notification.NotificationType;
import com.intellij.ui.JBColor;
import java.awt.Color;
import javax.swing.Icon;
import javax.swing.UIManager;

public final class MessageType {
    public static final MessageType ERROR = new MessageType(NotificationType.ERROR, "error", JBColor.RED);
    public static final MessageType INFO = new MessageType(NotificationType.INFORMATION, "information", JBColor.BLUE);
    public static final MessageType WARNING = new MessageType(NotificationType.WARNING, "warning", JBColor.ORANGE);

    private final NotificationType notificationType;
    private final String iconName;
    private final Color accent;

    private MessageType(NotificationType notificationType, String iconName, Color accent) {
        this.notificationType = notificationType;
        this.iconName = iconName;
        this.accent = accent;
    }

    public Icon getDefaultIcon() { return UIManager.getIcon("OptionPane." + iconName + "Icon"); }
    public Color getPopupBackground() { return JBColor.namedColor("ToolTip.background", JBColor.background()); }
    public Color getTitleForeground() { return JBColor.namedColor("ToolTip.foreground", JBColor.foreground()); }
    public Color getBorderColor() { return JBColor.namedColor("ToolTip.borderColor", accent); }
    public NotificationType toNotificationType() { return notificationType; }
}
