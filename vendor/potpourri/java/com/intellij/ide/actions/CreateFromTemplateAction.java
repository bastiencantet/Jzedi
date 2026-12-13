package com.intellij.ide.actions;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.LangDataKeys;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import java.util.function.Supplier;
import javax.swing.Icon;

public abstract class CreateFromTemplateAction<T extends PsiElement> extends AnAction {
    protected CreateFromTemplateAction() {}

    public CreateFromTemplateAction(String text, String description, Icon icon) {
        super(text, description, icon);
    }

    public CreateFromTemplateAction(Supplier<String> text, Supplier<String> description, Icon icon) {
        super(text);
        getTemplatePresentation().setDescriptionSupplier(description);
        getTemplatePresentation().setIcon(icon);
    }

    @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    @Override public void update(AnActionEvent event) {
        event.getPresentation().setEnabledAndVisible(isAvailable(event.getDataContext()));
    }

    protected boolean isAvailable(DataContext context) {
        var project = context.getData(CommonDataKeys.PROJECT);
        if (project == null || project.isDisposed()) return false;
        var editor = context.getData(CommonDataKeys.EDITOR);
        if (editor != null && editor.getSelectionModel().hasSelection()) return false;
        var view = context.getData(LangDataKeys.IDE_VIEW);
        if (view == null) return false;
        for (var directory : view.getDirectories()) {
            if (isDestination(directory, project)) return true;
        }
        return false;
    }

    @Override public final void actionPerformed(AnActionEvent event) {
        if (!isAvailable(event.getDataContext())) return;
        var project = event.getProject();
        var view = event.getData(LangDataKeys.IDE_VIEW);
        var directory = view.getOrChooseDirectory();
        if (!isDestination(directory, project)) return;

        var builder = new CreateFileFromTemplateDialog.Configuration();
        buildDialog(project, directory, builder);
        var selection = builder.choose(project);
        if (selection == null || !isDestination(directory, project)) return;
        var file = createFile(selection.name(), selection.template(), directory);
        if (file != null) view.selectElement(file);
    }

    private static boolean isDestination(PsiDirectory directory, Project project) {
        return project != null && !project.isDisposed() && directory != null && directory.isValid()
                && directory.isWritable() && directory.getProject() == project;
    }

    public boolean startInWriteAction() { return true; }

    protected abstract void buildDialog(Project project, PsiDirectory directory, CreateFileFromTemplateDialog.Builder builder);
    protected abstract String getActionName(PsiDirectory directory, String newName, String templateName);
    protected abstract T createFile(String name, String templateName, PsiDirectory directory);
}
