package com.intellij.ui;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.function.Function;
import javax.swing.JComponent;

public interface EditorNotificationProvider {
    ExtensionPointName<EditorNotificationProvider> EP_NAME =
            ExtensionPointName.create("com.intellij.editorNotificationProvider");

    Function<? super FileEditor, ? extends JComponent> collectNotificationData(Project project, VirtualFile file);
}
