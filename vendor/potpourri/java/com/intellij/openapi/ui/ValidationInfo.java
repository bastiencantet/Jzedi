package com.intellij.openapi.ui;

import javax.swing.JComponent;

public final class ValidationInfo {
    public final String message;
    public final JComponent component;
    public boolean okEnabled, warning;

    public ValidationInfo(String message) { this(message, null); }
    public ValidationInfo(String message, JComponent component) {
        this.message = java.util.Objects.requireNonNull(message);
        this.component = component;
    }

    public ValidationInfo withOKEnabled() { okEnabled = true; return this; }
    public ValidationInfo asWarning() { warning = true; return this; }
}
