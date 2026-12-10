package com.intellij.openapi.actionSystem;

import java.util.function.Supplier;
import javax.swing.Icon;

public abstract class ToggleAction extends AnAction implements Toggleable {
    public ToggleAction() {}

    public ToggleAction(String text) {
        super(text);
    }

    public ToggleAction(Supplier<String> text) {
        super(text);
    }

    public ToggleAction(String text, String description, Icon icon) {
        super(text, description, icon);
    }

    public ToggleAction(Supplier<String> text, Supplier<String> description, Icon icon) {
        super(text);
        getTemplatePresentation().setDescriptionSupplier(description);
        getTemplatePresentation().setIcon(icon);
    }

    public ToggleAction(Supplier<String> text, Icon icon) {
        this(text, Presentation.NULL_STRING, icon);
    }

    public abstract boolean isSelected(AnActionEvent event);

    public abstract void setSelected(AnActionEvent event, boolean selected);

    @Override
    public void update(AnActionEvent event) {
        Toggleable.setSelected(event.getPresentation(), isSelected(event));
    }

    @Override
    public void actionPerformed(AnActionEvent event) {
        boolean selected = !isSelected(event);
        setSelected(event, selected);
        Toggleable.setSelected(event.getPresentation(), selected);
    }
}
