package com.intellij.remoteServer.impl.runtime.ui;

import javax.swing.JComponent;
import javax.swing.JLabel;

public final class RemoteServersDeploymentManager {
    public interface MessagePanel {
        void setEmptyText(String text);
        JComponent getComponent();
    }
    public static MessagePanel createMessagePanel() {
        return new MessagePanel() {
            private final JLabel label = new JLabel();
            public void setEmptyText(String text) { label.setText(text); }
            public JComponent getComponent() { return label; }
        };
    }
}
