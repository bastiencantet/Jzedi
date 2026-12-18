package com.intellij.openapi.editor;

public interface FoldingModel {
    FoldRegion addFoldRegion(int start, int end, String text);
    void removeFoldRegion(FoldRegion region);
    FoldRegion[] getAllFoldRegions();
    boolean isOffsetCollapsed(int offset);
    FoldRegion getCollapsedRegionAtOffset(int offset);
    FoldRegion getFoldRegion(int start, int end);
    default void runBatchFoldingOperation(Runnable task) { runBatchFoldingOperation(task, true, true); }
    default void runBatchFoldingOperationDoNotCollapseCaret(Runnable task) { runBatchFoldingOperation(task, false, true); }
    void runBatchFoldingOperation(Runnable task, boolean moveCaret, boolean keepPosition);
}
