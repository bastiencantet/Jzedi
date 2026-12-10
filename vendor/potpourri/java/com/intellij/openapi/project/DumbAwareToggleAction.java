package com.intellij.openapi.project;

import com.intellij.openapi.actionSystem.ToggleAction;
import java.util.function.Supplier;
import javax.swing.Icon;

/** A toggle action that can run while project indices are unavailable. */
public abstract class DumbAwareToggleAction extends ToggleAction implements DumbAware {
    protected DumbAwareToggleAction() {}

    protected DumbAwareToggleAction(String text) {
        super(text);
    }

    protected DumbAwareToggleAction(Supplier<String> text) {
        super(text);
    }

    protected DumbAwareToggleAction(String text, String description, Icon icon) {
        super(text, description, icon);
    }

    protected DumbAwareToggleAction(Supplier<String> text, Supplier<String> description, Icon icon) {
        super(text, description, icon);
    }
}
