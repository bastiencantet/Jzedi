package com.intellij.openapi.fileEditor.impl.text;

import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.LightVirtualFile;

/** Hosts detached, in-memory text editor previews for window contributions. */
public class PsiAwareTextEditorProvider extends TextEditorProvider {
    @Override public boolean accept(Project project, VirtualFile file) { return file instanceof LightVirtualFile; }

    @Override public FileEditor createEditor(Project project, VirtualFile file) {
        if (!(file instanceof LightVirtualFile content))
            throw new IllegalArgumentException("Expected an in-memory editor preview");
        return createPreview(project, file, content.getContent(), true);
    }
}
