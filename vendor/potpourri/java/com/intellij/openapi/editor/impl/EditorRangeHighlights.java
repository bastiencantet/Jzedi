package com.intellij.openapi.editor.impl;

import com.intellij.openapi.editor.markup.RangeHighlighter;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.function.Predicate;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;

/** Tracks transient markup owned by one Swing editor, including two editors sharing a document. */
public final class EditorRangeHighlights {
    private record Lifetime(boolean hideByTextChange, boolean hideByAnyKey) {}

    private final JTextComponent component;
    private final Document document;
    private final IdentityHashMap<RangeHighlighter, Lifetime> ranges = new IdentityHashMap<>();
    private boolean released;

    private final DocumentListener edits = new DocumentListener() {
        @Override public void insertUpdate(DocumentEvent event) { clearMatching(Lifetime::hideByTextChange); }
        @Override public void removeUpdate(DocumentEvent event) { clearMatching(Lifetime::hideByTextChange); }
        @Override public void changedUpdate(DocumentEvent event) {}
    };

    private final KeyAdapter keys = new KeyAdapter() {
        @Override public void keyPressed(KeyEvent event) {
            if (event.getKeyCode() == KeyEvent.VK_ESCAPE) clearMatching(lifetime -> true);
            else clearMatching(Lifetime::hideByAnyKey);
        }
    };

    EditorRangeHighlights(JTextComponent component) {
        this.component = component;
        document = component.getDocument();
        document.addDocumentListener(edits);
        component.addKeyListener(keys);
    }

    public synchronized void track(RangeHighlighter range, boolean hideByTextChange, boolean hideByAnyKey) {
        if (released) throw new IllegalStateException("Editor is released");
        ranges.keySet().removeIf(highlighter -> !highlighter.isValid());
        ranges.put(Objects.requireNonNull(range), new Lifetime(hideByTextChange, hideByAnyKey));
    }

    public boolean remove(RangeHighlighter range) {
        synchronized (this) {
            if (ranges.remove(range) == null || !range.isValid()) return false;
        }
        range.dispose();
        return true;
    }

    private void clearMatching(Predicate<Lifetime> filter) {
        var expired = new ArrayList<RangeHighlighter>();
        synchronized (this) {
            ranges.entrySet().removeIf(entry -> {
                var range = entry.getKey();
                if (!range.isValid()) return true;
                if (!filter.test(entry.getValue())) return false;
                expired.add(range);
                return true;
            });
        }
        expired.forEach(RangeHighlighter::dispose);
    }

    void release() {
        synchronized (this) {
            released = true;
        }
        component.removeKeyListener(keys);
        document.removeDocumentListener(edits);
        clearMatching(lifetime -> true);
    }
}
