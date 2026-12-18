package com.intellij.openapi.editor.ex;

import com.intellij.openapi.editor.FoldRegion;

public interface FoldingListener {
    default void onFoldRegionStateChange(FoldRegion region) {}
    default void beforeFoldRegionDisposed(FoldRegion region) {}
    default void beforeFoldRegionRemoved(FoldRegion region) {}
    default void onFoldProcessingStart() {}
    default void onFoldProcessingEnd() {}
    default void onFoldInitializationStatusChanged(boolean value) {}
}
