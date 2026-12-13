package com.intellij.util.ui;

import javax.swing.JComponent;

public final class StatusText {
    public static final String TEXT_PROPERTY = "StatusText.text";

    private final JComponent owner;
    private final String defaultText;
    private String text;

    public StatusText(JComponent owner) { this(owner, ""); }
    public StatusText(JComponent owner, String defaultText) {
        this.owner = owner;
        this.defaultText = java.util.Objects.requireNonNull(defaultText);
    }

    public static String getDefaultEmptyText() { return "Nothing to show"; }
    public String getText() { return text == null ? defaultText : text; }
    public StatusText setText(String value) {
        String previous = getText();
        text = value == null ? "" : value;
        if (!text.equals(previous)) owner.putClientProperty(TEXT_PROPERTY, text);
        owner.repaint();
        return this;
    }

    public StatusText appendLine(String line) {
        return setText(text == null || text.isEmpty() ? line : text + "\n" + line);
    }

    public StatusText clear() { return setText(""); }
}
