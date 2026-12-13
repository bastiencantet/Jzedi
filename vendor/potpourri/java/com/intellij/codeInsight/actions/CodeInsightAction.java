package com.intellij.codeInsight.actions;

import com.intellij.codeInsight.CodeInsightActionHandler;
import com.intellij.ide.TrustedFiles;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiUtilBase;

public abstract class CodeInsightAction extends AnAction implements PerformWithDocumentsCommitted {
    @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }

    protected Editor getEditor(DataContext context, Project project, boolean forUpdate) {
        return CommonDataKeys.EDITOR.getData(context);
    }

    @Override public void update(AnActionEvent event) {
        var project = event.getProject();
        var presentation = event.getPresentation();
        if (project == null || project.isDisposed()) {
            presentation.setEnabled(false);
            return;
        }
        var context = event.getDataContext();
        var editor = getEditor(context, project, true);
        if (editor == null && event.isFromContextMenu()) presentation.setVisible(false);
        var file = currentFile(project, editor);
        if (file == null) {
            presentation.setEnabled(false);
            return;
        }
        update(presentation, project, editor, file, context, event.getPlace());
        if (presentation.isEnabledAndVisible()) {
            var handler = getHandler(context);
            var reason = refusal(project, editor, file, handler.startInWriteAction(),
                    handler.getElementToMakeWritable(file));
            if (reason != null) {
                presentation.setEnabled(false);
                presentation.setDescription(reason);
            }
        }
    }

    protected void update(Presentation presentation, Project project, Editor editor, PsiFile file) {
        presentation.setEnabled(isValidForFile(project, editor, file));
    }

    protected void update(Presentation presentation, Project project, Editor editor, PsiFile file,
                          DataContext context, String place) {
        update(presentation, project, editor, file);
    }

    protected boolean isValidForFile(Project project, Editor editor, PsiFile file) { return true; }

    protected abstract CodeInsightActionHandler getHandler();

    protected CodeInsightActionHandler getHandler(DataContext context) { return getHandler(); }

    protected String getCommandName() {
        var title = getTemplatePresentation().getText();
        return title == null ? "" : title;
    }

    @Override public void actionPerformed(AnActionEvent event) {
        var project = event.getProject();
        if (project == null || project.isDisposed() || !event.getPresentation().isEnabledAndVisible()) return;
        var context = event.getDataContext();
        perform(project, getEditor(context, project, false), context, event.getPlace());
    }

    public void actionPerformedImpl(Project project, Editor editor) {
        perform(project, editor, DataContext.EMPTY_CONTEXT, "");
    }

    private void perform(Project project, Editor editor, DataContext context, String place) {
        if (!isLive(project, editor)) return;
        var application = ApplicationManager.getApplication();
        application.assertIsDispatchThread();
        var document = editor.getDocument();
        var manager = PsiDocumentManager.getInstance(project);
        if (isPerformWithDocumentsCommitted() && !manager.isCommitted(document)) manager.commitDocument(document);
        var file = currentFile(project, editor);
        if (file == null) return;
        var presentation = getTemplatePresentation().clone();
        update(presentation, project, editor, file, context, place);
        if (!presentation.isEnabledAndVisible()) return;
        var handler = getHandler(context);
        boolean write = handler.startInWriteAction();
        var target = handler.getElementToMakeWritable(file);
        if (refusal(project, editor, file, write, target) != null) return;

        Runnable operation = () -> {
            if (currentFile(project, editor) == file && refusal(project, editor, file, write, target) == null)
                handler.invoke(project, editor, file);
        };
        Runnable command = operation;
        if (write) command = () -> application.runWriteAction(operation);
        else if (!document.isWritable()) command = () -> application.runReadAction(operation);
        CommandProcessor.getInstance().executeCommand(project, command, getCommandName(), null, document);
    }

    private static boolean isLive(Project project, Editor editor) {
        return project != null && !project.isDisposed() && editor != null && !editor.isDisposed()
                && editor.getProject() == project;
    }

    private static PsiFile currentFile(Project project, Editor editor) {
        if (!isLive(project, editor)) return null;
        var file = PsiUtilBase.getPsiFileInEditor(editor, project);
        if (file == null || !file.isValid() || file.getProject() != project) return null;
        var virtualFile = file.getVirtualFile();
        return virtualFile != null && virtualFile.isValid() && virtualFile == editor.getVirtualFile() ? file : null;
    }

    private static String refusal(Project project, Editor editor, PsiFile file, boolean write, PsiElement target) {
        var document = editor.getDocument();
        if (write || target != null) {
            if (!document.isWritable() || editor.isViewer()) return "The editor is read-only.";
            if (target != null && (!target.isValid() || target.getContainingFile() != file))
                return "The action targets a different or unavailable file.";
        }
        var virtualFile = file.getVirtualFile();
        if ((write || target != null || document.isWritable()) && !TrustedFiles.isTrusted(virtualFile, project))
            return "The editor file is not approved for editing.";
        if ((write || target != null) && (!virtualFile.isWritable() || !(target == null ? file : target).isWritable()))
            return "The action target is read-only.";
        return null;
    }
}
