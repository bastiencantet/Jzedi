package com.intellij.ui;

import java.awt.BorderLayout;
import javax.swing.*;

public class InlineBannerBase extends JPanel {
    private final JPanel iconPanel = new JPanel();
    private final JEditorPane message = new JEditorPane();

    public InlineBannerBase(EditorNotificationPanel.Status status, int gap, String text) {
        super(new BorderLayout(gap, gap));
        iconPanel.setOpaque(false);
        var icon = UIManager.getIcon(switch (status) {
            case Error -> "OptionPane.errorIcon";
            case Warning -> "OptionPane.warningIcon";
            case Info, Success -> "OptionPane.informationIcon";
        });
        if (icon != null) iconPanel.add(new JLabel(icon));
        message.setContentType("text/plain");
        message.setText(text);
        message.setEditable(false);
        message.setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(gap, gap, gap, gap));
    }

    public JPanel getIconPanel() { return iconPanel; }
    public JEditorPane getMessage() { return message; }
}
