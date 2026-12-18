package com.intellij.openapi.editor.actionSystem;

import com.intellij.codeInsight.editorActions.TypedHandler;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.Editor;
import java.util.Objects;

public class TypedAction {
    private final Application owner = ApplicationManager.getApplication();
    private volatile TypedActionHandler handler = new TypedHandler(
            (editor, c, context) -> editor.getCaretModel().runForEachCaret(caret -> replaceSelection(caret, c)));
    private volatile TypedActionHandler rawHandler = new DefaultRawHandler();

    public static TypedAction getInstance() { return ApplicationManager.getApplication().getService(TypedAction.class); }

    public TypedActionHandler getHandler() { checkOwner(); return handler; }
    public synchronized TypedActionHandler setupHandler(TypedActionHandler value) {
        checkOwner();
        var previous = handler;
        handler = Objects.requireNonNull(value);
        return previous;
    }

    public TypedActionHandler getRawHandler() { checkOwner(); return rawHandler; }
    public synchronized TypedActionHandler setupRawHandler(TypedActionHandler value) {
        checkOwner();
        var previous = rawHandler;
        rawHandler = Objects.requireNonNull(value);
        return previous;
    }

    public void beforeActionPerformed(Editor editor, char c, DataContext context, ActionPlan plan) {
        checkOwner();
        Objects.requireNonNull(plan);
        if (canEdit(editor, c) && rawHandler instanceof TypedActionHandlerEx extended)
            extended.beforeExecute(editor, c, context, plan);
    }

    public final void actionPerformed(Editor editor, char c, DataContext context) {
        checkOwner();
        Objects.requireNonNull(context);
        if (c == '\t' && !editor.isDisposed() && !editor.isViewer() && editor.getDocument().isWritable()) {
            owner.assertIsDispatchThread();
            if (com.intellij.codeInsight.template.impl.TemplateManagerImpl.handleNavigation(editor, java.awt.event.KeyEvent.VK_TAB, false)) return;
            var project = editor.getProject();
            var current = potpourri.WindowPool.currentWindowProject();
            if (project != null && !project.isDisposed() && (current == null || current == project)) {
                com.intellij.codeInsight.template.TemplateManager.getInstance(project).startTemplate(editor, c);
            }
            return;
        }
        if (!canEdit(editor, c)) return;
        owner.assertIsDispatchThread();
        var project = editor.getProject();
        var owner = potpourri.WindowPool.currentWindowProject();
        if (project != null && owner != null && project != owner)
            throw new IllegalArgumentException("The editor belongs to another worker");
        if (project != null && project.isDisposed()) return;
        rawHandler.execute(editor, c, context);
    }

    private void checkOwner() {
        if (owner.isDisposed() || ApplicationManager.getApplication() != owner)
            throw new IllegalStateException("The typed action belongs to another or closed worker");
    }

    private static boolean canEdit(Editor editor, char c) {
        return !editor.isDisposed() && !editor.isViewer() && editor.getDocument().isWritable()
                && c != 0 && !Character.isISOControl(c) && !Character.isSurrogate(c);
    }

    private static void replaceSelection(Caret caret, char c) {
        var document = caret.getEditor().getDocument();
        int start = caret.getSelectionStart();
        document.replaceString(start, caret.getSelectionEnd(), String.valueOf(c));
        if (caret.isValid()) caret.moveToOffset(start + 1);
    }

    private final class DefaultRawHandler implements TypedActionHandlerEx {
        @Override public void beforeExecute(Editor editor, char c, DataContext context, ActionPlan plan) {
            if (handler instanceof TypedActionHandlerEx extended) extended.beforeExecute(editor, c, context, plan);
        }

        @Override public void execute(Editor editor, char c, DataContext context) {
            checkOwner();
            var document = editor.getDocument();
            CommandProcessor.getInstance().executeCommand(editor.getProject(),
                    () -> owner.runWriteAction(() -> handler.execute(editor, c, context)),
                    "Typing", document, document);
        }
    }
}
