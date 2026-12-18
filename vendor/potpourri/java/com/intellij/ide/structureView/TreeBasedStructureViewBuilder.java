package com.intellij.ide.structureView;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.TextEditor;
import com.intellij.openapi.project.Project;

public abstract class TreeBasedStructureViewBuilder implements StructureViewBuilder {
    public abstract StructureViewModel createStructureViewModel(Editor editor);

    @Override public StructureView createStructureView(FileEditor fileEditor, Project project) {
        var editor = fileEditor instanceof TextEditor text ? text.getEditor() : null;
        return createStructureView(fileEditor, project, createStructureViewModel(editor));
    }

    public StructureView createStructureView(FileEditor editor, Project project, StructureViewModel model) {
        return StructureViewFactory.getInstance(project).createStructureView(editor, model, project, isRootNodeShown());
    }

    public boolean isRootNodeShown() { return true; }
}
