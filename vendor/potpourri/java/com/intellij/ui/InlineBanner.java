package com.intellij.ui;

import java.awt.BorderLayout;
import javax.swing.JButton;
import kotlin.jvm.internal.DefaultConstructorMarker;

public class InlineBanner extends InlineBannerBase {
    private final JButton close = new JButton("Close");

    public InlineBanner(String message, EditorNotificationPanel.Status status) {
        super(status, 6, message);
        add(getIconPanel(), BorderLayout.WEST);
        add(getMessage(), BorderLayout.CENTER);
        close.addActionListener(event -> setVisible(false));
        add(close, BorderLayout.EAST);
    }

    public InlineBanner(String message, EditorNotificationPanel.Status status, int mask,
                        DefaultConstructorMarker marker) {
        this(message, (mask & 2) != 0 ? EditorNotificationPanel.Status.Info : status);
    }

    public InlineBanner setMessage(String message) { getMessage().setText(message); return this; }
    public InlineBanner showCloseButton(boolean visible) { close.setVisible(visible); return this; }
}
