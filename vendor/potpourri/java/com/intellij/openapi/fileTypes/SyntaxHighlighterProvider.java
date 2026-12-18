package com.intellij.openapi.fileTypes;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

@FunctionalInterface
public interface SyntaxHighlighterProvider {
    SyntaxHighlighter create(FileType fileType, Project project, VirtualFile file);
}
