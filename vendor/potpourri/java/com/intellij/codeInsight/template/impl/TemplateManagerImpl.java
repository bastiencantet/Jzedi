package com.intellij.codeInsight.template.impl;

import com.intellij.codeInsight.template.Template;
import com.intellij.codeInsight.template.TemplateEditingListener;
import com.intellij.codeInsight.template.TemplateManager;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.TextRange;
import com.intellij.util.PairProcessor;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class TemplateManagerImpl extends TemplateManager implements Disposable {
    private static final Key<TemplateState> ACTIVE = Key.create("bridge.template.active");
    private final Application owner = ApplicationManager.getApplication();
    private final Project project;
    private final Set<TemplateState> sessions = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean disposed;

    public TemplateManagerImpl(Project project) { this.project = Objects.requireNonNull(project); }

    @Override public Template createTemplate(String key, String group) { return new TemplateImpl(key, group); }
    @Override public Template createTemplate(String key, String group, String text) { return new TemplateImpl(key, text, group); }

    public static TemplateState getTemplateState(Editor editor) {
        if (editor == null || editor.isDisposed()) return null;
        var state = editor.getUserData(ACTIVE);
        if (state == null || state.isDisposed() || state.getProject().isDisposed()) return null;
        var manager = state.getProject().getService(TemplateManagerImpl.class);
        return manager.sessions.contains(state) && manager.owns(editor) ? state : null;
    }

    public static boolean handleNavigation(Editor editor, int key, boolean backwards) {
        var state = getTemplateState(editor);
        if (state == null) return false;
        if (key == KeyEvent.VK_ESCAPE) state.cancelTemplate();
        else if (key == KeyEvent.VK_TAB && backwards) state.previousTab();
        else if (key == KeyEvent.VK_TAB) state.nextTab();
        else return false;
        return true;
    }

    public static void editorReleased(Editor editor) {
        var state = editor.getUserData(ACTIVE);
        if (state != null) state.cancelTemplate();
    }

    @Override public Template getActiveTemplate(Editor editor) {
        var state = owns(editor) ? getTemplateState(editor) : null;
        return state == null ? null : state.getTemplate();
    }

    @Override public boolean finishTemplate(Editor editor) {
        var state = owns(editor) ? getTemplateState(editor) : null;
        if (state == null || state.isFinished()) return false;
        state.gotoEnd();
        return true;
    }

    @Override public TemplateState runTemplate(Editor editor, Template template) {
        return start(editor, template, null, null, null, null, true, null);
    }

    @Override public void startTemplate(Editor editor, Template template) { runTemplate(editor, template); }
    @Override public void startTemplate(Editor editor, String selection, Template template) {
        start(editor, template, selection, null, null, null, true, null);
    }
    @Override public void startTemplate(Editor editor, Template template, TemplateEditingListener listener) {
        start(editor, template, null, null, listener, null, true, null);
    }
    @Override public void startTemplate(Editor editor, Template template, boolean separate, Map<String, String> predefined,
            TemplateEditingListener listener) {
        start(editor, template, null, predefined, listener, null, separate, null);
    }
    @Override public void startTemplate(Editor editor, Template template, TemplateEditingListener listener,
            PairProcessor<? super String, ? super String> processor) {
        start(editor, template, null, null, listener, processor, true, null);
    }

    @Override public boolean startTemplate(Editor editor, char shortcut) {
        var operation = prepareTemplate(editor, shortcut, null);
        if (operation == null) return false;
        operation.run();
        return true;
    }

    public Runnable prepareTemplate(Editor editor, char shortcut, PairProcessor<? super String, ? super String> processor) {
        if (!canEdit(editor) || editor.getSelectionModel().hasSelection()) return null;
        int offset = editor.getCaretModel().getOffset();
        var settings = TemplateSettings.getInstance();
        int maxKey = settings.getMaxKeyLength();
        var document = editor.getDocument();
        int from = Math.max(0, offset - maxKey - 1);
        var prefix = document.getText(new TextRange(from, offset));
        var templates = settings.collectMatchingCandidates(prefix, shortcut, false);
        if (templates.isEmpty()) return null;
        var template = templates.get(0);
        long stamp = document.getModificationStamp();
        return () -> {
            if (canEdit(editor) && document.getModificationStamp() == stamp && editor.getCaretModel().getOffset() == offset)
                start(editor, template, null, null, null, processor, true, offset - template.getKey().length());
        };
    }

    private TemplateState start(Editor editor, Template candidate, String selection, Map<String, String> predefined,
            TemplateEditingListener listener, PairProcessor<? super String, ? super String> processor,
            boolean separateCommand, Integer prefixStart) {
        if (!owns(editor)) throw new IllegalArgumentException("The template editor belongs to another or closed project");
        owner.assertIsDispatchThread();
        if (!canEdit(editor)) throw new IllegalStateException("A live template requires a writable editor with one caret");
        if (!(candidate instanceof TemplateImpl definition))
            throw new IllegalArgumentException("The template was not created by this platform");
        if (definition.isDeactivated()) throw new IllegalStateException("The live template is disabled");
        editorReleased(editor);
        var caret = editor.getCaretModel().getCurrentCaret();
        String selected = selection == null ? Objects.toString(caret.getSelectedText(), "") : selection;
        var state = new TemplateState(this, owner, editor, definition, selected, predefined, processor);
        if (listener != null) state.addTemplateStateListener(listener);
        int start = prefixStart == null ? caret.getSelectionStart() : prefixStart;
        int end = caret.getSelectionEnd();
        sessions.add(state);
        editor.putUserData(ACTIVE, state);
        try {
            Runnable operation = () -> state.insert(start, end);
            if (separateCommand) CommandProcessor.getInstance().executeCommand(project, operation, "Expand live template", null,
                    editor.getDocument());
            else operation.run();
            return state;
        } catch (RuntimeException | Error failure) {
            state.dispose();
            throw failure;
        }
    }

    private boolean owns(Editor editor) {
        return !disposed && !owner.isDisposed() && !project.isDisposed() && editor != null && !editor.isDisposed()
                && editor.getProject() == project && ApplicationManager.getApplication() == owner;
    }

    private boolean canEdit(Editor editor) {
        return owns(editor) && editor.getCaretModel().getAllCarets().size() == 1
                && !editor.isViewer() && editor.getDocument().isWritable();
    }

    void ended(TemplateState state) {
        sessions.remove(state);
        var editor = state.getEditor();
        if (editor.getUserData(ACTIVE) == state) editor.putUserData(ACTIVE, null);
    }

    @Override public void dispose() {
        disposed = true;
        for (var state : new ArrayList<>(sessions)) state.dispose();
    }
}
