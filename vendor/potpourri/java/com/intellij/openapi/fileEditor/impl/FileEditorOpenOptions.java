package com.intellij.openapi.fileEditor.impl;

import kotlin.jvm.functions.Function0;
import kotlin.jvm.internal.DefaultConstructorMarker;

public final class FileEditorOpenOptions {
    public final boolean selectAsCurrent, reuseOpen, usePreviewTab, requestFocus;
    public final int index;

    public FileEditorOpenOptions(boolean select, boolean reuse, boolean preview, boolean focus, boolean pin,
                                 int index, boolean exactState, FileEditorManagerImpl.OpenMode mode,
                                 boolean waitForOpen, boolean singleton, Function0<?> explicitProvider,
                                 int mask, DefaultConstructorMarker marker) {
        if (mode != null && mode != FileEditorManagerImpl.OpenMode.DEFAULT || explicitProvider != null)
            throw new UnsupportedOperationException("The window bridge supports editor tabs only");
        selectAsCurrent = (mask & 1) != 0 || select;
        reuseOpen = (mask & 2) == 0 && reuse;
        usePreviewTab = (mask & 4) == 0 && preview;
        requestFocus = (mask & 8) == 0 && focus;
        this.index = (mask & 32) == 0 ? index : -1;
    }
}
