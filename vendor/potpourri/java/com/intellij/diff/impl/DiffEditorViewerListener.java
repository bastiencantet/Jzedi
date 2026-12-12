package com.intellij.diff.impl;

import java.util.EventListener;

public interface DiffEditorViewerListener extends EventListener {
    default void onActiveFileChanged() {}
}
