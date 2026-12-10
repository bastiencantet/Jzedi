package com.intellij.openapi.ui;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.border.Border;

public class ComponentValidator {
    public static final Function<JComponent, JComponent> CWBB_PROVIDER =
            component -> component instanceof TextFieldWithBrowseButton browse ? browse.getTextField() : component;
    private static final String PROPERTY = "bridge.componentValidator";
    private Supplier<? extends ValidationInfo> validator, focusValidator;
    private Function<? super JComponent, ? extends JComponent> outlineProvider = component -> component;
    private boolean enabled = true;
    private JComponent component, outline;
    private Border originalBorder;
    private ValidationInfo info;

    private final FocusAdapter focus = new FocusAdapter() {
        @Override public void focusLost(FocusEvent event) {
            enabled = true;
            if (focusValidator != null && component.isEnabled()) updateInfo(focusValidator.get());
            else revalidate();
        }
    };

    public ComponentValidator(Disposable parent) { Disposer.register(parent, this::detach); }

    public ComponentValidator withValidator(Supplier<? extends ValidationInfo> value) {
        validator = value;
        return this;
    }

    public ComponentValidator withFocusValidator(Supplier<? extends ValidationInfo> value) {
        focusValidator = value;
        return this;
    }

    public ComponentValidator withOutlineProvider(Function<? super JComponent, ? extends JComponent> value) {
        outlineProvider = value;
        return this;
    }

    public ComponentValidator andStartOnFocusLost() { enabled = false; return this; }

    public ComponentValidator installOn(JComponent input) {
        detach();
        getInstance(input).ifPresent(ComponentValidator::detach);
        component = input;
        outline = outlineProvider.apply(input);
        originalBorder = outline.getBorder();
        outline.addFocusListener(focus);
        input.putClientProperty(PROPERTY, this);
        return this;
    }

    public static Optional<ComponentValidator> getInstance(JComponent component) {
        return component.getClientProperty(PROPERTY) instanceof ComponentValidator installed
                ? Optional.of(installed) : Optional.empty();
    }

    public void enableValidation() { enabled = true; revalidate(); }

    public void revalidate() {
        if (enabled && component != null)
            updateInfo(component.isEnabled() && validator != null ? validator.get() : null);
    }

    public ValidationInfo getValidationInfo() { return info; }

    public void updateInfo(ValidationInfo value) {
        info = value;
        if (outline != null)
            outline.setBorder(value == null ? originalBorder
                    : BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(
                            value.warning ? Color.ORANGE.darker() : Color.RED.darker()), originalBorder));
    }

    private void detach() {
        if (outline == null) return;
        outline.removeFocusListener(focus);
        outline.setBorder(originalBorder);
        if (getInstance(component).orElse(null) == this) component.putClientProperty(PROPERTY, null);
        component = outline = null;
        info = null;
    }

    public static ValidationInfo firstBlocking(Component component) {
        if (!component.isVisible() || !component.isEnabled()) return null;
        if (component instanceof JComponent input) {
            var installed = getInstance(input).orElse(null);
            if (installed != null) {
                installed.enableValidation();
                var validation = installed.getValidationInfo();
                if (validation != null && !validation.okEnabled && !validation.warning) return validation;
            }
        }
        if (component instanceof Container group)
            for (Component child : group.getComponents()) {
                var validation = firstBlocking(child);
                if (validation != null) return validation;
            }
        return null;
    }
}
