package com.intellij.openapi.editor.ex;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.*;
import java.util.List;

public interface FoldingModelEx extends FoldingModel {
    void setFoldingEnabled(boolean value);
    boolean isFoldingEnabled();
    boolean intersectsRegion(int start, int end);
    int getLastCollapsedRegionBefore(int offset);
    FoldRegion[] fetchTopLevel();
    FoldRegion createFoldRegion(int start, int end, String text, FoldingGroup group, boolean fixed);
    void addListener(FoldingListener listener, Disposable parent);
    void clearFoldRegions();
    void rebuild();
    List<FoldRegion> getGroupedRegions(FoldingGroup group);
    List<FoldRegion> getRegionsOverlappingWith(int start, int end);
    void clearDocumentRangesModificationStatus();
    boolean hasDocumentRegionChangedFor(FoldRegion region);
}
