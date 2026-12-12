package com.intellij.openapi.ui;

import com.intellij.ui.components.JBPanel;
import java.awt.GridBagLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

public class DialogPanel extends JBPanel<DialogPanel> {
    private final List<Function0<?>> apply = new ArrayList<>();
    private final List<Function0<?>> reset = new ArrayList<>();
    private final List<Function0<Boolean>> modified = new ArrayList<>();
    private final List<Runnable> validators = new ArrayList<>();
    private final List<Supplier<ValidationInfo>> inputValidators = new ArrayList<>();
    private final List<Function1<? super Function0<Unit>, Unit>> validationRequestors = new ArrayList<>();
    private final List<DialogPanel> integratedPanels = new ArrayList<>();
    private volatile Runnable validationChanged;
    private int registeredRequestors;

    public static final class InvalidInput extends IllegalArgumentException {
        public InvalidInput(String message) { super(message); }
    }

    public DialogPanel() { super(new GridBagLayout()); }

    public void addApplyCallback(Function0<?> action) { apply.add(action); }
    public void addResetCallback(Function0<?> action) { reset.add(action); }
    public void addModifiedCallback(Function0<Boolean> action) { modified.add(action); }
    public void addValidationCallback(Runnable validator) { validators.add(validator); }
    public void addInputValidator(Supplier<ValidationInfo> validator) { inputValidators.add(validator); }
    public void addValidationRequestor(Function1<? super Function0<Unit>, Unit> requestor) {
        validationRequestors.add(requestor);
    }

    public void startValidation(Runnable onChange) {
        validationChanged = onChange;
        Function0<Unit> request = this::requestValidation;
        while (registeredRequestors < validationRequestors.size()) {
            validationRequestors.get(registeredRequestors).invoke(request);
            registeredRequestors++;
        }
        integratedPanels.forEach(panel -> panel.startValidation(onChange));
    }

    public void stopValidation() {
        validationChanged = null;
        integratedPanels.forEach(DialogPanel::stopValidation);
    }

    private Unit requestValidation() {
        var listener = validationChanged;
        if (listener != null) listener.run();
        return Unit.INSTANCE;
    }

    public ValidationInfo inputValidation() {
        ValidationInfo advisory = null;
        for (var validator : inputValidators) {
            var result = validator.get();
            if (result == null) continue;
            if (blocks(result)) return result;
            if (advisory == null) advisory = result;
        }
        return advisory;
    }

    public static boolean blocks(ValidationInfo result) {
        return result != null && !result.warning && !result.okEnabled;
    }

    public void apply() {
        validateInput();
        apply.forEach(Function0::invoke);
    }
    public void validateInput() {
        var result = inputValidation();
        if (blocks(result)) throw new InvalidInput(result.message);
        validators.forEach(Runnable::run);
    }
    public void reset() { reset.forEach(Function0::invoke); }
    public boolean isModified() { return modified.stream().anyMatch(action -> Boolean.TRUE.equals(action.invoke())); }

    public void registerIntegratedPanel(DialogPanel panel) {
        integratedPanels.add(panel);
        addInputValidator(panel::inputValidation);
        addValidationCallback(panel::validateInput);
        addApplyCallback(() -> { panel.apply(); return null; });
        addResetCallback(() -> { panel.reset(); return null; });
        addModifiedCallback(panel::isModified);
    }
}
