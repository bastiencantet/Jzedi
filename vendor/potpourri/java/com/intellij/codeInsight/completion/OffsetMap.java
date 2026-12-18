package com.intellij.codeInsight.completion;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.util.Disposer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

public final class OffsetMap implements Disposable {
    private static final int INVALID = -1;
    private final Document document;
    private final Disposable listenerScope = Disposer.newDisposable("Completion offsets");
    private final Map<OffsetKey, Integer> offsets = new LinkedHashMap<>();
    private final Set<OffsetKey> modified = new HashSet<>();
    private boolean disposed;

    public OffsetMap(Document document) {
        this.document = Objects.requireNonNull(document);
        EditorFactory.getInstance().getEventMulticaster().addDocumentListener(new DocumentListener() {
            @Override public void documentChanged(DocumentEvent event) {
                if (event.getDocument() == document) moveOffsets(event);
            }
        }, listenerScope);
    }

    public Document getDocument() { return document; }

    public synchronized void addOffset(OffsetKey key, int offset) {
        Objects.requireNonNull(key);
        if (disposed) throw new IllegalStateException("Completion offsets are disposed");
        if (offset < 0) {
            removeOffset(key);
            return;
        }
        if (offset > document.getTextLength()) throw new IllegalArgumentException("Offset exceeds document length");
        if (offsets.put(key, offset) != null) modified.add(key);
    }

    public synchronized int getOffset(OffsetKey key) {
        var offset = offsets.get(key);
        if (offset == null) throw new IllegalArgumentException("Unknown completion offset: " + key);
        if (offset == INVALID) {
            removeOffset(key);
            throw new IllegalStateException("Completion offset was overwritten: " + key);
        }
        return offset;
    }

    public synchronized boolean containsOffset(OffsetKey key) {
        return offsets.getOrDefault(key, INVALID) != INVALID;
    }

    public synchronized void removeOffset(OffsetKey key) { offsets.remove(key); }
    public synchronized boolean wasModified(OffsetKey key) { return modified.contains(key); }

    public synchronized List<OffsetKey> getAllOffsets() {
        var keys = new ArrayList<OffsetKey>();
        offsets.forEach((key, offset) -> {
            if (offset != INVALID) keys.add(key);
        });
        return keys;
    }

    private synchronized void moveOffsets(DocumentEvent event) {
        int start = event.getOffset();
        int oldEnd = start + event.getOldLength();
        int added = event.getNewLength();
        offsets.replaceAll((key, offset) -> {
            if (offset < start) return offset;
            if (offset > oldEnd || offset == oldEnd && oldEnd > start)
                return offset + added - event.getOldLength();
            if (offset == start) return key.isMovableToRight() ? start + added : start;
            return INVALID;
        });
    }

    public OffsetMap copyOffsets(Document target) { return mapOffsets(target, Function.identity()); }

    public OffsetMap mapOffsets(Document target, Function<? super Integer, Integer> mapping) {
        var snapshot = new LinkedHashMap<OffsetKey, Integer>();
        synchronized (this) { snapshot.putAll(offsets); }
        var copy = new OffsetMap(target);
        try {
            snapshot.forEach((key, offset) -> {
                if (offset != INVALID) copy.addOffset(key, mapping.apply(offset));
            });
            return copy;
        } catch (RuntimeException | Error failure) {
            copy.dispose();
            throw failure;
        }
    }

    @Override public void dispose() {
        synchronized (this) {
            if (disposed) return;
            disposed = true;
            offsets.clear();
            modified.clear();
        }
        Disposer.dispose(listenerScope);
    }

    @Override public synchronized String toString() { return offsets.toString(); }
}
