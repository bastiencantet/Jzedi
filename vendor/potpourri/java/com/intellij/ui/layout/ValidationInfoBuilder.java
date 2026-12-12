package com.intellij.ui.layout;

import com.intellij.openapi.ui.ValidationInfo;
import java.util.Objects;
import javax.swing.JComponent;

public final class ValidationInfoBuilder {
    private final JComponent component;

    public ValidationInfoBuilder(JComponent component) { this.component = Objects.requireNonNull(component); }

    public JComponent getComponent() { return component; }
    public ValidationInfo error(String message) { return new ValidationInfo(message, component); }
    public ValidationInfo warning(String message) { return error(message).asWarning().withOKEnabled(); }
}
