package com.intellij.openapi.fileChooser;

import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public interface FileChooserDialog {
    DataKey<Boolean> PREFER_LAST_OVER_TO_SELECT = PathChooserDialog.PREFER_LAST_OVER_EXPLICIT;

    default VirtualFile[] choose(VirtualFile toSelect, Project project) {
        return toSelect == null ? choose(project) : choose(project, toSelect);
    }

    VirtualFile[] choose(Project project, VirtualFile... toSelect);
}
