package com.intellij.diff.editor;

import com.intellij.diff.impl.DiffEditorViewer;
import com.intellij.openapi.project.Project;

public abstract class DiffViewerVirtualFile extends DiffVirtualFileBase {
    public DiffViewerVirtualFile(String name) { super(name); }

    public abstract DiffEditorViewer createViewer(Project project);
}
