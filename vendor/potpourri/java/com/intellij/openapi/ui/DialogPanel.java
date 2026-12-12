package com.intellij.openapi.ui;

import com.intellij.ui.components.JBPanel;
import java.awt.GridBagLayout;
import java.util.ArrayList;
import java.util.List;
import kotlin.jvm.functions.Function0;

public class DialogPanel extends JBPanel<DialogPanel> {
    private final List<Function0<?>> apply = new ArrayList<>();
    private final List<Function0<?>> reset = new ArrayList<>();
    private final List<Function0<Boolean>> modified = new ArrayList<>();
    private final List<Runnable> validators = new ArrayList<>();

    public static final class InvalidInput extends IllegalArgumentException {
        public InvalidInput(String message) { super(message); }
    }

    public DialogPanel() { super(new GridBagLayout()); }

    public void addApplyCallback(Function0<?> action) { apply.add(action); }
    public void addResetCallback(Function0<?> action) { reset.add(action); }
    public void addModifiedCallback(Function0<Boolean> action) { modified.add(action); }
    public void addValidationCallback(Runnable validator) { validators.add(validator); }

    public void apply() {
        validateInput();
        apply.forEach(Function0::invoke);
    }
    private void validateInput() { validators.forEach(Runnable::run); }
    public void reset() { reset.forEach(Function0::invoke); }
    public boolean isModified() { return modified.stream().anyMatch(action -> Boolean.TRUE.equals(action.invoke())); }

    public void registerIntegratedPanel(DialogPanel panel) {
        addValidationCallback(panel::validateInput);
        addApplyCallback(() -> { panel.apply(); return null; });
        addResetCallback(() -> { panel.reset(); return null; });
        addModifiedCallback(panel::isModified);
    }
}
