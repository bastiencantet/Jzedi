package com.intellij.util.ui;

import javax.swing.JComponent;

public final class StatusText {
    private final JComponent owner;
    private String text = "";

    public StatusText(JComponent owner) { this.owner = owner; }
    public String getText() { return text; }

    public StatusText setText(String value) {
        text = value == null ? "" : value;
        owner.repaint();
        return this;
    }

    public StatusText appendLine(String line) {
        return setText(text.isEmpty() ? line : text + "\n" + line);
    }

    public StatusText clear() { return setText(""); }
}
