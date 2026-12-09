package com.intellij.openapi.actionSystem;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import java.util.Objects;

public final class AnActionEvent {
    private final PsiFile file;
    private final Project project;
    private final int caret;

    public AnActionEvent(PsiFile file, Project project, int caret) {
        this.file = file;
        this.project = project;
        this.caret = caret;
    }

    public Project getProject() { return project; }
    @SuppressWarnings("unchecked")
    public <T> T getData(DataKey<T> key) {
        return (T) switch (key.getName()) {
            case "psi.File" -> file;
            case "psi.Element" -> file.findElementAt(caret);
            case "project" -> project;
            default -> null;
        };
    }
    public <T> T getRequiredData(DataKey<T> key) {
        return Objects.requireNonNull(getData(key), "Unavailable data key: " + key.getName());
    }
}
