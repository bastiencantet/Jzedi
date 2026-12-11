package com.intellij.openapi.roots;

import com.intellij.openapi.project.Project;

public final class ModuleRootEvent extends java.util.EventObject {
    public ModuleRootEvent(Project project) { super(project); }
    public Project getProject() { return (Project)getSource(); }
}
