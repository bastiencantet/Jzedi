package com.intellij.openapi.fileEditor;

public abstract class WeighedFileEditorProvider implements FileEditorProvider {
    public double getWeight() { return 1.0; }
    @Override public boolean isDumbAware() { return true; }
}
