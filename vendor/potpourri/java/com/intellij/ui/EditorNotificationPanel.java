package com.intellij.ui;

import com.intellij.openapi.editor.colors.ColorKey;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import java.awt.Color;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;

public class EditorNotificationPanel extends JPanel {
    public enum Status {
        Info("OptionPane.informationIcon"), Success("OptionPane.informationIcon"),
        Warning("OptionPane.warningIcon"), Error("OptionPane.errorIcon");

        private final String iconName;
        Status(String iconName) { this.iconName = iconName; }
        public Icon getIcon() { return UIManager.getIcon(iconName); }
    }

    private final JLabel text = new JLabel();

    public EditorNotificationPanel() { this((Color) null, Status.Info); }

    public EditorNotificationPanel(Color color, Status status) {
        if (color != null) setBackground(color);
        text.setIcon(status.getIcon());
        add(text);
    }

    public EditorNotificationPanel(ColorKey key, Status status) {
        this(EditorColorsManager.getInstance().getGlobalScheme().getColor(key), status);
    }

    public void setText(String message) { text.setText(message); }
    public HyperlinkLabel createActionLabel(String label, Runnable callback) {
        var action = new HyperlinkLabel(label);
        action.addActionListener(event -> callback.run());
        add(action);
        return action;
    }
}
