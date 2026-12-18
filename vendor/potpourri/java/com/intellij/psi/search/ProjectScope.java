package com.intellij.psi.search;

import com.intellij.openapi.project.Project;

public final class ProjectScope {
    private ProjectScope() {}
    public static GlobalSearchScope getProjectScope(Project project) { return GlobalSearchScope.projectScope(project); }
    public static GlobalSearchScope getContentScope(Project project) { return GlobalSearchScope.projectScope(project); }
    public static GlobalSearchScope getAllScope(Project project) { return GlobalSearchScope.allScope(project); }
    public static GlobalSearchScope getLibrariesScope(Project project) { return GlobalSearchScope.librariesScope(project); }
    public static GlobalSearchScope getEverythingScope(Project project) { return GlobalSearchScope.everythingScope(project); }
}
