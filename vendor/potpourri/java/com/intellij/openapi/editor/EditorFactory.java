package com.intellij.openapi.editor;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.event.EditorFactoryEvent;
import com.intellij.openapi.editor.event.EditorFactoryListener;
import com.intellij.openapi.editor.event.EditorEventMulticaster;
import com.intellij.openapi.editor.impl.*;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Detached Swing previews do not replace the active action's PSI or file bindings. */
public abstract class EditorFactory {
    private static final EditorFactory INSTANCE = new EditorFactory() {};
    private final Map<ClassLoader, List<EditorFactoryListener>> listeners = new IdentityHashMap<>();

    public void addEditorFactoryListener(EditorFactoryListener listener, Disposable parent) {
        var loader = potpourri.WindowPool.pluginCallerLoader();
        synchronized (listeners) {
            var group = listeners.computeIfAbsent(loader, ignored -> new ArrayList<>());
            group.add(listener);
            try {
                Disposer.register(parent, () -> {
                    synchronized (listeners) {
                        group.remove(listener);
                        if (group.isEmpty()) listeners.remove(loader);
                    }
                });
            } catch (RuntimeException error) {
                group.remove(listener);
                if (group.isEmpty()) listeners.remove(loader);
                throw error;
            }
        }
    }

    private List<EditorFactoryListener> currentListeners() {
        synchronized (listeners) {
            return List.copyOf(listeners.getOrDefault(potpourri.WindowPool.pluginCallerLoader(), List.of()));
        }
    }

    public static EditorFactory getInstance() { return INSTANCE; }
    public EditorEventMulticaster getEventMulticaster() {
        return com.intellij.openapi.application.ApplicationManager.getApplication().getService(EditorDocumentEvents.class);
    }
    public Document createDocument(CharSequence source) { return new PreviewDocument(source); }
    public Editor createEditor(Document document) { return createEditor(document, null); }
    public Editor createViewer(Document document) { return createViewer(document, null); }
    public Editor createEditor(Document document, Project project) { return create(document, project, false); }
    public Editor createEditor(Document document, Project project, EditorKind kind) {
        return create(document, project, kind == EditorKind.CONSOLE);
    }
    public Editor createViewer(Document document, Project project) { return create(document, project, true); }
    private Editor create(Document document, Project project, boolean viewer) {
        return createEditor(document, project, null, viewer);
    }

    public Editor createEditor(Document document, Project project, VirtualFile file, boolean viewer) {
        if (!(document instanceof PreviewDocument preview))
            throw new IllegalArgumentException("Expected a detached preview document");
        var editor = new EditorImpl(preview, project, file, viewer);
        var event = new EditorFactoryEvent(this, editor);
        try {
            for (var listener : currentListeners()) listener.editorCreated(event);
        } catch (RuntimeException | LinkageError failure) {
            editor.release();
            throw failure;
        }
        return editor;
    }
    public void releaseEditor(Editor editor) {
        if (!(editor instanceof EditorImpl preview)) throw new IllegalArgumentException("Not a preview editor");
        if (preview.isDisposed()) return;
        preview.release();
        var event = new EditorFactoryEvent(this, editor);
        for (var listener : currentListeners()) listener.editorReleased(event);
    }
}
