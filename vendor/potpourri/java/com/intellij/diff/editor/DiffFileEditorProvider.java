package com.intellij.diff.editor;

import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorPolicy;
import com.intellij.openapi.fileEditor.impl.DefaultPlatformFileEditorProvider;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public final class DiffFileEditorProvider implements DefaultPlatformFileEditorProvider, DumbAware {
    public static final DiffFileEditorProvider INSTANCE = new DiffFileEditorProvider();

    @Override public boolean accept(Project project, VirtualFile file) { return file instanceof DiffViewerVirtualFile; }
    @Override public boolean acceptRequiresReadAction() { return false; }

    @Override public FileEditor createEditor(Project project, VirtualFile file) {
        if (!(file instanceof DiffViewerVirtualFile viewerFile))
            throw new IllegalArgumentException("Expected a diff viewer file");
        return new DiffEditorViewerFileEditor(project, file, viewerFile.createViewer(project));
    }

    @Override public String getEditorTypeId() { return "DiffEditor"; }
    @Override public FileEditorPolicy getPolicy() { return FileEditorPolicy.NONE; }
}
