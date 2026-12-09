package com.intellij.openapi.actionSystem;

import com.intellij.openapi.project.Project;
import java.util.Objects;

public final class AnActionEvent {
    private final DataContext context;
    private final Presentation presentation = new Presentation();

    private final String place;
    private final java.awt.event.InputEvent input;

    public AnActionEvent(DataContext context) { this(context, "JzediActionPicker", null); }
    private AnActionEvent(DataContext context, String place, java.awt.event.InputEvent input) {
        this.context = context;
        this.place = place;
        this.input = input;
    }
    public static AnActionEvent createFromAnAction(AnAction action, java.awt.event.InputEvent input,
                                                    String place, DataContext context) {
        var event = new AnActionEvent(context, place, input);
        event.presentation.copyFrom(action.getTemplatePresentation());
        return event;
    }
    public String getPlace() { return place; }
    public java.awt.event.InputEvent getInputEvent() { return input; }
    public int getModifiers() { return input == null ? 0 : input.getModifiersEx(); }
    public ActionManager getActionManager() { return ActionManager.getInstance(); }
    public DataContext getDataContext() { return context; }
    public Presentation getPresentation() { return presentation; }
    public Project getProject() { return getData(CommonDataKeys.PROJECT); }
    public <T> T getData(DataKey<T> key) { return key.getData(context); }
    public <T> T getRequiredData(DataKey<T> key) {
        return Objects.requireNonNull(getData(key), "Unavailable data key: " + key.getName());
    }
}
