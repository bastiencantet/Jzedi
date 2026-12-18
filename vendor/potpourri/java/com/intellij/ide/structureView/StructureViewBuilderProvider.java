package com.intellij.ide.structureView;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

public interface StructureViewBuilderProvider {
    StructureViewBuilder getStructureViewBuilder(FileType type, VirtualFile file, Project project);
}
