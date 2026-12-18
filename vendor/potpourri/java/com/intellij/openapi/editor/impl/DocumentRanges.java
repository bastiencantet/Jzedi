package com.intellij.openapi.editor.impl;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.RangeMarker;
import com.intellij.openapi.editor.ReadOnlyFragmentModificationException;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.ex.RangeMarkerEx;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.UserDataHolderBase;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/** Per-document marker and listener state shared by Swing documents and editor snapshots. */
public final class DocumentRanges {
    private static final Key<DocumentRanges> KEY = Key.create("bridge.document.ranges");
    private static final AtomicLong IDS = new AtomicLong();

    private final Document document;
    private final List<WeakReference<Marker>> markers = new ArrayList<>();
    private final List<Marker> guards = new ArrayList<>();
    private final CopyOnWriteArrayList<DocumentListener> listeners = new CopyOnWriteArrayList<>();
    private int checkingGuards;
    private boolean closed;

    private DocumentRanges(Document document) { this.document = document; }

    public static DocumentRanges get(Document document) {
        synchronized (document) {
            var state = document.getUserData(KEY);
            if (state == null) {
                state = new DocumentRanges(document);
                document.putUserData(KEY, state);
            }
            return state;
        }
    }

    static DocumentRanges existing(Document document) { return document.getUserData(KEY); }

    public static void close(Document document) {
        var state = get(document);
        synchronized (state) {
            state.closed = true;
            for (var reference : state.markers) {
                var marker = reference.get();
                if (marker != null) marker.valid = false;
            }
            state.markers.clear();
            state.guards.clear();
        }
        state.listeners.clear();
    }

    public synchronized RangeMarker create(int start, int end, boolean surviveExternalChange) {
        Objects.checkFromToIndex(start, end, document.getTextLength());
        if (closed) throw new IllegalStateException("The document has been detached");
        markers.removeIf(reference -> reference.get() == null);
        var marker = new Marker(start, end, surviveExternalChange);
        markers.add(new WeakReference<>(marker));
        return marker;
    }

    public synchronized RangeMarker guard(int start, int end) {
        var marker = (Marker) create(start, end, true);
        guards.add(marker);
        return marker;
    }

    public synchronized void removeGuard(RangeMarker marker) {
        if (guards.remove(marker)) marker.dispose();
    }

    public synchronized RangeMarker rangeGuard(int start, int end) {
        Objects.checkFromToIndex(start, end, document.getTextLength());
        return findGuard(start, end);
    }

    public synchronized void startCheckingGuards() { checkingGuards++; }
    public synchronized void stopCheckingGuards() {
        if (checkingGuards == 0) throw new IllegalStateException("Guarded block checking has not started");
        checkingGuards--;
    }

    synchronized void checkGuards(DocumentEvent event) {
        if (checkingGuards == 0) return;
        var guard = findGuard(event.getOffset(), event.getOffset() + event.getOldLength());
        if (guard != null) throw new ReadOnlyFragmentModificationException(event, guard);
    }

    private Marker findGuard(int start, int end) {
        for (var guard : guards) {
            if (start == end) {
                if (start > guard.start && start < guard.end
                        || start == guard.start && guard.greedyLeft || start == guard.end && guard.greedyRight) return guard;
            } else if (start < guard.end && guard.start < end) return guard;
        }
        return null;
    }

    public void addListener(DocumentListener listener) {
        Objects.requireNonNull(listener);
        synchronized (this) {
            if (closed) throw new IllegalStateException("The document has been detached");
            listeners.addIfAbsent(listener);
        }
    }

    public void addListener(DocumentListener listener, Disposable parent) {
        addListener(listener);
        if (!Disposer.tryRegister(parent, () -> removeListener(listener))) {
            removeListener(listener);
            throw new IllegalStateException("Document listener parent is disposed");
        }
    }

    public void removeListener(DocumentListener listener) { listeners.remove(listener); }
    List<DocumentListener> listeners() { return List.copyOf(listeners); }

    synchronized void update(DocumentEvent event, boolean wholeReplacement) {
        var preserved = wholeReplacement && !markers.isEmpty() ? Edit.survivingPart(event) : null;
        var edit = Edit.forEvent(event);
        for (var iterator = markers.iterator(); iterator.hasNext();) {
            var marker = iterator.next().get();
            if (marker == null || !marker.valid) {
                iterator.remove();
                continue;
            }
            marker.update(marker.persistent && preserved != null ? preserved : edit);
            if (!marker.valid) {
                guards.remove(marker);
                iterator.remove();
            }
        }
    }

    private record Edit(int start, int end, int length) {
        static Edit forEvent(DocumentEvent event) {
            return new Edit(event.getOffset(), event.getOffset() + event.getOldLength(), event.getNewLength());
        }

        static Edit survivingPart(DocumentEvent event) {
            var old = event.getOldFragment();
            var value = event.getNewFragment();
            int prefix = 0;
            int common = Math.min(old.length(), value.length());
            while (prefix < common && old.charAt(prefix) == value.charAt(prefix)) prefix++;
            int suffix = 0;
            while (suffix < common - prefix
                    && old.charAt(old.length() - suffix - 1) == value.charAt(value.length() - suffix - 1)) suffix++;
            return new Edit(event.getOffset() + prefix, event.getOffset() + old.length() - suffix,
                    value.length() - prefix - suffix);
        }

        int delta() { return length - (end - start); }
    }

    private final class Marker extends UserDataHolderBase implements RangeMarkerEx {
        private final long id = IDS.incrementAndGet();
        private final boolean persistent;
        private volatile int start;
        private volatile int end;
        private volatile boolean valid = true;
        private boolean greedyLeft;
        private boolean greedyRight;

        Marker(int start, int end, boolean persistent) {
            this.start = start;
            this.end = end;
            this.persistent = persistent;
        }

        @Override public long getId() { return id; }
        @Override public Document getDocument() { return document; }
        @Override public int getStartOffset() { return start; }
        @Override public int getEndOffset() { return end; }
        @Override public boolean isValid() { return valid; }
        @Override public boolean isGreedyToLeft() { synchronized (DocumentRanges.this) { return greedyLeft; } }
        @Override public boolean isGreedyToRight() { synchronized (DocumentRanges.this) { return greedyRight; } }
        @Override public void setGreedyToLeft(boolean value) { synchronized (DocumentRanges.this) { greedyLeft = value; } }
        @Override public void setGreedyToRight(boolean value) { synchronized (DocumentRanges.this) { greedyRight = value; } }
        @Override public void dispose() {
            synchronized (DocumentRanges.this) {
                valid = false;
                guards.remove(this);
                markers.removeIf(reference -> reference.get() == this);
            }
        }

        private void update(Edit edit) {
            if (start == end) {
                if (edit.start < start && start < edit.end) valid = false;
                else if (edit.start == start && edit.end == start && greedyRight) end += edit.length;
                else if (start > edit.end || start == edit.end && edit.start != edit.end) shift(edit.delta());
                return;
            }
            if (edit.start > end || edit.start == end && !greedyRight) return;
            if (start > edit.end || start == edit.end && !greedyLeft) {
                shift(edit.delta());
            } else if (start <= edit.start && end >= edit.end) {
                end += edit.delta();
            } else if (start >= edit.start && end > edit.end) {
                start = edit.start + edit.length;
                end += edit.delta();
            } else if (start < edit.start && end <= edit.end) {
                end = edit.start;
            } else {
                valid = false;
            }
        }

        private void shift(int delta) { start += delta; end += delta; }

        @Override public String toString() { return "RangeMarker(" + start + ", " + end + ", valid=" + valid + ")"; }
    }
}
