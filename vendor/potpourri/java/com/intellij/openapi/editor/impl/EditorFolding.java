package com.intellij.openapi.editor.impl;

import com.intellij.lang.folding.LanguageFolding;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.*;
import com.intellij.openapi.editor.ex.FoldingListener;
import com.intellij.openapi.editor.ex.FoldingModelEx;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.psi.PsiDocumentManager;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

public final class EditorFolding implements FoldingModelEx {
    private static final Key<EditorFolding> KEY = Key.create("bridge.editor.folding");
    private final Editor editor;
    private final ArrayList<Region> regions = new ArrayList<>();
    private final List<FoldingListener> listeners = new CopyOnWriteArrayList<>();
    private int depth;
    private boolean enabled = true;
    private boolean moveCaret = true;

    private EditorFolding(Editor editor) { this.editor = editor; }
    public static FoldingModelEx get(Editor editor) {
        synchronized (editor) {
            var model = editor.getUserData(KEY);
            if (model == null) {
                model = new EditorFolding(editor);
                editor.putUserData(KEY, model);
            }
            return model;
        }
    }

    @Override public void runBatchFoldingOperation(Runnable task, boolean move, boolean keepPosition) {
        if (editor.isDisposed()) throw new IllegalStateException("Editor disposed");
        boolean outer = depth++ == 0;
        boolean old = moveCaret;
        moveCaret = old && move;
        try {
            if (outer) listeners.forEach(FoldingListener::onFoldProcessingStart);
            task.run();
        } finally {
            moveCaret = old;
            depth--;
            if (outer) listeners.forEach(FoldingListener::onFoldProcessingEnd);
        }
    }
    @Override public void addListener(FoldingListener listener, Disposable parent) {
        listeners.add(listener);
        Disposer.register(parent, () -> listeners.remove(listener));
    }

    @Override public FoldRegion addFoldRegion(int start, int end, String text) {
        return createFoldRegion(start, end, text, null, false);
    }
    @Override public FoldRegion createFoldRegion(int start, int end, String text, FoldingGroup group, boolean fixed) {
        if (editor.isDisposed() || start < 0 || start >= end || end > editor.getDocument().getTextLength()) return null;
        for (var region : getAllFoldRegions()) {
            int a = region.getStartOffset(), b = region.getEndOffset();
            if ((a == start && b == end) || (a < start && start < b && b < end)
                    || (start < a && a < end && end < b)) return null;
        }
        var result = new Region(start, end, text, group, fixed);
        regions.add(result);
        return result;
    }
    @Override public void removeFoldRegion(FoldRegion region) {
        if (!regions.remove(region)) return;
        var item = (Region) region;
        try {
            listeners.forEach(listener -> listener.beforeFoldRegionRemoved(item));
            listeners.forEach(listener -> listener.beforeFoldRegionDisposed(item));
        } finally { item.marker.dispose(); }
    }
    @Override public void clearFoldRegions() {
        for (var region : List.copyOf(regions)) removeFoldRegion(region);
    }
    @Override public FoldRegion[] getAllFoldRegions() {
        for (var region : List.copyOf(regions)) if (!region.isValid()) removeFoldRegion(region);
        regions.sort(Comparator.comparingInt(Region::getStartOffset).thenComparingInt(region -> -region.getEndOffset()));
        return regions.toArray(FoldRegion[]::new);
    }
    @Override public List<FoldRegion> getGroupedRegions(FoldingGroup group) {
        return java.util.Arrays.stream(getAllFoldRegions()).filter(region -> region.getGroup() == group).toList();
    }
    @Override public List<FoldRegion> getRegionsOverlappingWith(int start, int end) {
        return java.util.Arrays.stream(getAllFoldRegions())
                .filter(region -> region.getStartOffset() < end && start < region.getEndOffset()).toList();
    }
    @Override public boolean intersectsRegion(int start, int end) {
        return !getRegionsOverlappingWith(start, end).isEmpty();
    }
    @Override public FoldRegion getFoldRegion(int start, int end) {
        for (var region : getAllFoldRegions())
            if (start == region.getStartOffset() && end == region.getEndOffset()) return region;
        return null;
    }
    @Override public FoldRegion[] fetchTopLevel() {
        if (!enabled) return FoldRegion.EMPTY_ARRAY;
        var result = new ArrayList<FoldRegion>();
        int end = -1;
        for (var region : getAllFoldRegions()) {
            if (region.isExpanded() || region.getStartOffset() < end) continue;
            result.add(region);
            end = region.getEndOffset();
        }
        return result.toArray(FoldRegion[]::new);
    }
    @Override public FoldRegion getCollapsedRegionAtOffset(int offset) {
        for (var region : fetchTopLevel()) if (region.getTextRange().containsOffset(offset)) return region;
        return null;
    }
    @Override public boolean isOffsetCollapsed(int offset) { return getCollapsedRegionAtOffset(offset) != null; }
    @Override public int getLastCollapsedRegionBefore(int offset) {
        int index = -1;
        for (var region : fetchTopLevel()) if (region.getEndOffset() <= offset) index++;
        return index;
    }
    @Override public void setFoldingEnabled(boolean value) { enabled = value; }
    @Override public boolean isFoldingEnabled() { return enabled; }
    @Override public void clearDocumentRangesModificationStatus() {
        for (var region : regions) if (region.isValid()) region.saved = region.getTextRange();
    }
    @Override public boolean hasDocumentRegionChangedFor(FoldRegion region) {
        return region instanceof Region r && r.getEditor() == editor && (!r.isValid() || !r.saved.equals(r.getTextRange()));
    }

    @Override public void rebuild() {
        if (editor.isDisposed() || editor.getProject() == null || editor.getProject().isDisposed()) return;
        var document = editor.getDocument();
        var psi = PsiDocumentManager.getInstance(editor.getProject()).getPsiFile(document);
        if (psi == null || !psi.isValid()) return;
        var builders = LanguageFolding.INSTANCE.allForLanguage(psi.getLanguage());
        runBatchFoldingOperation(() -> {
            var previous = new java.util.HashMap<TextRange,Boolean>();
            for (var item : List.copyOf(regions)) if (item.generated) {
                if (item.isValid()) previous.put(item.getTextRange(), item.isExpanded());
                removeFoldRegion(item);
            }
            for (var builder : builders) {
                for (var descriptor : LanguageFolding.buildFoldingDescriptors(builder, psi, document, false)) {
                    var range = descriptor.getRange();
                    var region = (Region) createFoldRegion(range.getStartOffset(), range.getEndOffset(),
                            Objects.requireNonNullElse(descriptor.getPlaceholderText(), "…"),
                            descriptor.getGroup(), descriptor.isNonExpandable());
                    if (region == null) continue;
                    region.generated = true;
                    region.setGutterMarkEnabledForSingleLine(descriptor.isGutterMarkEnabledForSingleLine());
                    region.setExpanded(previous.getOrDefault(range, !builder.isCollapsedByDefault(descriptor)));
                }
            }
        });
    }

    private final class Region extends UserDataHolderBase implements FoldRegion {
        private final FoldingGroup group;
        private final RangeMarker marker;
        private final boolean fixed;
        private TextRange saved;
        private String text;
        private boolean expanded, muted, gutter, generated;
        private Region(int start, int end, String text, FoldingGroup group, boolean fixed) {
            this.text = Objects.requireNonNull(text);
            this.group = group;
            this.fixed = fixed;
            expanded = !fixed;
            marker = editor.getDocument().createRangeMarker(start, end);
            saved = marker.getTextRange();
        }
        @Override public Editor getEditor() { return editor; }
        @Override public Document getDocument() { return marker.getDocument(); }
        @Override public boolean isValid() {
            return !editor.isDisposed() && marker.isValid() && getEndOffset() > getStartOffset();
        }
        @Override public int getStartOffset() { return marker.getStartOffset(); }
        @Override public int getEndOffset() { return marker.getEndOffset(); }
        @Override public void setGreedyToLeft(boolean value) { marker.setGreedyToLeft(value); }
        @Override public void setGreedyToRight(boolean value) { marker.setGreedyToRight(value); }
        @Override public boolean isGreedyToLeft() { return marker.isGreedyToLeft(); }
        @Override public boolean isGreedyToRight() { return marker.isGreedyToRight(); }
        @Override public void dispose() { removeFoldRegion(this); }
        @Override public FoldingGroup getGroup() { return group; }
        @Override public boolean isExpanded() { return expanded; }
        @Override public boolean shouldNeverExpand() { return fixed; }
        @Override public void setExpanded(boolean value) {
            if (!isValid() || (value && fixed)) return;
            List<FoldRegion> affected = group == null ? List.of(this) : getGroupedRegions(group);
            for (var item : affected) {
                var region = (Region) item;
                if (region.expanded == value || (value && region.fixed)) continue;
                if (!value) {
                    var caret = editor.getCaretModel();
                    if (caret.getOffset() > region.getStartOffset() && caret.getOffset() < region.getEndOffset()) {
                        if (!moveCaret) continue;
                        caret.moveToOffset(region.getStartOffset());
                    }
                }
                region.expanded = value;
                listeners.forEach(listener -> listener.onFoldRegionStateChange(region));
            }
        }
        @Override public String getPlaceholderText() { return text; }
        @Override public void setPlaceholderText(String value) { text = Objects.requireNonNull(value); }
        @Override public void setInnerHighlightersMuted(boolean value) { muted = value; }
        @Override public boolean areInnerHighlightersMuted() { return muted; }
        @Override public void setGutterMarkEnabledForSingleLine(boolean value) { gutter = value; }
        @Override public boolean isGutterMarkEnabledForSingleLine() { return gutter; }
    }
}
