package com.intellij.openapi.editor.impl;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.highlighter.EditorHighlighter;
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory;
import com.intellij.openapi.editor.highlighter.HighlighterClient;
import com.intellij.openapi.fileTypes.PlainSyntaxHighlighter;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import java.lang.ref.WeakReference;
import java.util.Objects;

/** Attaches one live highlighter per editor and disconnects it when replaced or released. */
public final class EditorHighlighterSupport {
    private static final Key<Attachment> ATTACHMENT = Key.create("Editor.Highlighter");

    private EditorHighlighterSupport() {}

    public static EditorHighlighter get(Editor editor) {
        synchronized (editor) {
            var current = editor.getUserData(ATTACHMENT);
            if (current != null) return current.highlighter;
            var factory = EditorHighlighterFactory.getInstance();
            var file = editor.getVirtualFile();
            var highlighter = file == null ? factory.createEditorHighlighter(new PlainSyntaxHighlighter(), editor.getColorsScheme())
                    : factory.createEditorHighlighter(file, editor.getColorsScheme(), editor.getProject());
            attach(editor, highlighter);
            return highlighter;
        }
    }

    public static void attach(Editor editor, EditorHighlighter highlighter) {
        Objects.requireNonNull(highlighter);
        synchronized (editor) {
            if (editor.isDisposed()) throw new IllegalStateException("The editor is disposed");
            var previous = editor.getUserData(ATTACHMENT);
            if (previous != null && previous.highlighter == highlighter) return;
            var document = editor.getDocument();
            var project = editor.getProject();
            var reference = new WeakReference<>(editor);
            highlighter.setEditor(new HighlighterClient() {
                @Override public Project getProject() { return project; }
                @Override public Document getDocument() { return document; }
                @Override public void repaint(int start, int end) {
                    var current = reference.get();
                    if (current != null && !current.isDisposed()) current.getContentComponent().repaint();
                }
            });
            highlighter.setText(document.getImmutableCharSequence());
            var next = new Attachment(highlighter, document);
            var events = ApplicationManager.getApplication().getService(EditorDocumentEvents.class);
            next.close = events.addScopedDocumentListener(next);
            editor.putUserData(ATTACHMENT, next);
            if (previous != null) previous.detach();
        }
    }

    public static void colorsChanged(Editor editor, EditorColorsScheme scheme) {
        var current = editor.getUserData(ATTACHMENT);
        if (current != null) current.highlighter.setColorScheme(scheme);
    }

    public static void release(Editor editor) {
        synchronized (editor) {
            var current = editor.getUserData(ATTACHMENT);
            if (current != null) {
                editor.putUserData(ATTACHMENT, null);
                current.detach();
            }
        }
    }

    private static final class Attachment implements DocumentListener {
        private final EditorHighlighter highlighter;
        private final Document document;
        private Runnable close;

        Attachment(EditorHighlighter highlighter, Document document) {
            this.highlighter = highlighter;
            this.document = document;
        }

        void detach() { close.run(); }

        @Override public void beforeDocumentChange(DocumentEvent event) {
            if (event.getDocument() == document) highlighter.beforeDocumentChange(event);
        }

        @Override public void documentChanged(DocumentEvent event) {
            if (event.getDocument() == document) highlighter.documentChanged(event);
        }
    }

}
