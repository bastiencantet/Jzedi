package com.intellij.codeInsight.editorActions;

import com.intellij.codeInsight.AutoPopupController;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.actionSystem.ActionPlan;
import com.intellij.openapi.editor.actionSystem.TypedActionHandler;
import com.intellij.openapi.editor.actionSystem.TypedActionHandlerEx;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import potpourri.EditorTypingPsi;
import potpourri.WindowPool;

public class TypedHandler implements TypedActionHandlerEx {
    private final TypedActionHandler original;

    public TypedHandler(TypedActionHandler original) { this.original = original; }

    @Override public void beforeExecute(Editor editor, char c, DataContext context, ActionPlan plan) {
        Objects.requireNonNull(plan);
        if (original instanceof TypedActionHandlerEx handler) {
            handler.beforeExecute(editor, c, context, plan);
            return;
        }
        if (editor.getCaretModel().getCaretCount() != 1 || editor.isViewer() || !editor.getDocument().isWritable()) return;
        var project = editor.getProject();
        if (file(editor, project, context, false) != null) {
            for (var delegate : delegates())
                if (!delegate.isImmediatePaintingEnabled(editor, c, context)) return;
        }
        var caret = editor.getCaretModel().getCurrentCaret();
        plan.replace(caret.getSelectionStart(), caret.getSelectionEnd(), String.valueOf(c));
        plan.setCaretOffset(caret.getSelectionStart() + 1);
    }

    @Override public void execute(Editor editor, char c, DataContext context) {
        Objects.requireNonNull(context);
        if (editor.isDisposed() || editor.isViewer() || !editor.getDocument().isWritable()) return;
        var application = ApplicationManager.getApplication();
        application.assertIsDispatchThread();
        var project = editor.getProject();
        var worker = WindowPool.currentWindowProject();
        if (project != null && worker != null && project != worker)
            throw new IllegalArgumentException("The editor belongs to another worker");
        if (project != null && project.isDisposed()) return;
        boolean completed = false;
        try {
            if (application.isWriteAccessAllowed()) type(editor, c, context, project);
            else application.runWriteAction(() -> type(editor, c, context, project));
            completed = true;
        } finally {
            AutoPopupController.typingFinished(editor, completed);
        }
    }

    private void type(Editor editor, char c, DataContext context, Project project) {
        var file = file(editor, project, context, true);
        if (file == null) {
            if (original != null) original.execute(editor, c, context);
            return;
        }
        var delegates = delegates();
        for (var delegate : delegates) delegate.newTypingStarted(c, editor, context);
        editor.getCaretModel().runForEachCaret(caret -> typeAtCaret(editor, c, project, file, delegates, caret));
    }

    private static void typeAtCaret(Editor editor, char c, Project project, PsiFile file,
                                    List<TypedHandlerDelegate> delegates, Caret caret) {
        if (!caret.isValid() || !editor.getDocument().isWritable()) return;
        var selectionFile = refreshed(editor, project, file);
        if (caret == editor.getCaretModel().getPrimaryCaret())
            stopped(delegates, delegate -> delegate.checkAutoPopup(c, project, editor, selectionFile));
        if (stopped(delegates, delegate -> delegate.beforeSelectionRemoved(c, project, editor, selectionFile))) return;
        var document = editor.getDocument();
        if (caret.hasSelection()) {
            int start = caret.getSelectionStart();
            document.deleteString(start, caret.getSelectionEnd());
            if (!caret.isValid()) return;
            caret.moveToOffset(start);
        }
        var before = refreshed(editor, project, file);
        var type = before.getFileType();
        if (stopped(delegates, delegate -> delegate.beforeCharTyped(c, project, editor, before, type))) return;
        if (!caret.isValid() || !document.isWritable()) return;
        int offset = caret.getOffset();
        document.insertString(offset, String.valueOf(c));
        if (caret.isValid()) caret.moveToOffset(offset + 1);
        var after = refreshed(editor, project, file);
        stopped(delegates, delegate -> delegate.charTyped(c, project, editor, after));
    }

    private static PsiFile refreshed(Editor editor, Project project, PsiFile fallback) {
        var current = EditorTypingPsi.currentFile(editor, project);
        return current == null ? fallback : current;
    }

    private static boolean stopped(List<TypedHandlerDelegate> delegates,
                                   Function<TypedHandlerDelegate, TypedHandlerDelegate.Result> call) {
        for (var delegate : delegates) {
            ProgressManager.checkCanceled();
            switch (Objects.requireNonNull(call.apply(delegate))) {
                case STOP -> { return true; }
                case DEFAULT -> { return false; }
                case CONTINUE -> { }
            }
        }
        return false;
    }

    private static PsiFile file(Editor editor, Project project, DataContext context, boolean refresh) {
        if (project == null || project.isDisposed()) return null;
        var document = editor.getDocument();
        var file = refresh ? EditorTypingPsi.currentFile(editor, project)
                : PsiDocumentManager.getInstance(project).getPsiFile(document);
        if (file != null && file.isValid()) return file;
        file = CommonDataKeys.PSI_FILE.getData(context);
        return file != null && file.isValid() && file.getProject() == project && file.getFileDocument() == document ? file : null;
    }

    private static List<TypedHandlerDelegate> delegates() {
        var application = (ApplicationManager) ApplicationManager.getApplication();
        var loader = WindowPool.pluginCallerLoader();
        var delegates = new ArrayList<TypedHandlerDelegate>();
        for (var name : application.declaredImplementations("@com.intellij.typedHandler:")) {
            try {
                var type = Class.forName(name, false, loader).asSubclass(TypedHandlerDelegate.class);
                delegates.add(application.getService(type));
            } catch (ClassNotFoundException | ClassCastException failure) {
                throw new IllegalStateException("Cannot resolve typed handler " + name, failure);
            }
        }
        for (var delegate : TypedHandlerDelegate.EP_NAME.getExtensionList()) {
            if (!delegates.contains(delegate)) delegates.add(delegate);
        }
        return List.copyOf(delegates);
    }
}
