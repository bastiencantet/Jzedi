package com.intellij.openapi.editor.impl;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.event.EditorEventMulticaster;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.ThrowableComputable;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/** Dispatches one coherent edit notification to listeners in the owning window application. */
public final class EditorDocumentEvents implements EditorEventMulticaster {
    private final CopyOnWriteArrayList<DocumentListener> listeners = new CopyOnWriteArrayList<>();

    @Override public void addDocumentListener(DocumentListener listener, Disposable parent) {
        listeners.add(Objects.requireNonNull(listener));
        if (!Disposer.tryRegister(parent, () -> listeners.remove(listener))) {
            listeners.remove(listener);
            throw new IllegalStateException("Document listener parent is disposed");
        }
    }

    Runnable addScopedDocumentListener(DocumentListener listener) {
        listeners.add(Objects.requireNonNull(listener));
        return () -> listeners.remove(listener);
    }

    public static <E extends Throwable> void edit(Application owner, Document document, int offset,
            String previous, String replacement, ThrowableComputable<Void, E> operation) throws E {
        var recordUndo = com.intellij.openapi.command.undo.UndoManager.documentEdit(owner, document, offset, previous, replacement);
        var events = owner.isDisposed() ? null : owner.getServiceIfCreated(EditorDocumentEvents.class);
        var ranges = DocumentRanges.existing(document);
        if (ranges == null && (events == null || events.listeners.isEmpty())) {
            operation.compute();
            recordUndo.run();
            return;
        }
        var event = new DocumentEvent(document, offset, previous, replacement);
        boolean wholeReplacement = offset == 0 && previous.length() == document.getTextLength();
        var global = events == null ? java.util.List.<DocumentListener>of() : java.util.List.copyOf(events.listeners);
        var local = ranges == null ? java.util.List.<DocumentListener>of() : ranges.listeners();
        if (ranges != null) ranges.checkGuards(event);
        for (var listener : global) listener.beforeDocumentChange(event);
        for (var listener : local) listener.beforeDocumentChange(event);
        operation.compute();
        ranges = DocumentRanges.existing(document);
        if (ranges != null) ranges.update(event, wholeReplacement);
        recordUndo.run();
        for (var listener : local) listener.documentChanged(event);
        for (var listener : global) listener.documentChanged(event);
    }
}
