package com.intellij.openapi.actionSystem;

import com.intellij.openapi.project.Project;
import java.util.Objects;

public final class AnActionEvent {
    private final DataContext context;
    private final Presentation presentation = new Presentation();

    public AnActionEvent(DataContext context) { this.context = context; }
    public DataContext getDataContext() { return context; }
    public Presentation getPresentation() { return presentation; }
    public Project getProject() { return getData(CommonDataKeys.PROJECT); }
    public <T> T getData(DataKey<T> key) { return key.getData(context); }
    public <T> T getRequiredData(DataKey<T> key) {
        return Objects.requireNonNull(getData(key), "Unavailable data key: " + key.getName());
    }
}
