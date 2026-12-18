package com.intellij.ide.structureView;

@FunctionalInterface
public interface FileEditorPositionListener {
    void onCurrentElementChanged();
}
