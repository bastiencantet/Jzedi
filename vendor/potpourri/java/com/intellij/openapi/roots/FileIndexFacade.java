package com.intellij.openapi.roots;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.vfs.VirtualFile;

public abstract class FileIndexFacade {
    protected final Project myProject;

    protected FileIndexFacade(Project project) { myProject = project; }
    public static FileIndexFacade getInstance(Project project) { return project.getService(Local.class); }

    public abstract boolean isInContent(VirtualFile file);
    public abstract boolean isInSource(VirtualFile file);
    public abstract boolean isInSourceContent(VirtualFile file);
    public abstract boolean isInLibrary(VirtualFile file);
    public abstract boolean isInLibraryClasses(VirtualFile file);
    public abstract boolean isInLibrarySource(VirtualFile file);
    public abstract boolean isExcludedFile(VirtualFile file);
    public abstract boolean isUnderIgnored(VirtualFile file);
    public abstract boolean isIndexable(VirtualFile file);
    public abstract Module getModuleForFile(VirtualFile file);
    public abstract boolean isValidAncestor(VirtualFile ancestor, VirtualFile file);
    public abstract ModificationTracker getRootModificationTracker();
    public boolean isInProjectScope(VirtualFile file) { return isInContent(file) && !isExcludedFile(file); }

    private static final class Local extends FileIndexFacade {
        private Local(Project project) { super(project); }
        private ProjectFileIndex index() { return ProjectFileIndex.getInstance(myProject); }
        @Override public boolean isInContent(VirtualFile file) { return index().isInContent(file); }
        @Override public boolean isInSource(VirtualFile file) { return index().isInSource(file); }
        @Override public boolean isInSourceContent(VirtualFile file) { return index().isInSourceContent(file); }
        @Override public boolean isInLibrary(VirtualFile file) { return index().isInLibrary(file); }
        @Override public boolean isInLibraryClasses(VirtualFile file) { return index().isInLibraryClasses(file); }
        @Override public boolean isInLibrarySource(VirtualFile file) { return index().isInLibrarySource(file); }
        @Override public boolean isExcludedFile(VirtualFile file) { return index().isExcluded(file); }
        @Override public boolean isUnderIgnored(VirtualFile file) { return index().isUnderIgnored(file); }
        @Override public boolean isIndexable(VirtualFile file) { return index().isInProject(file) && !index().isExcluded(file); }
        @Override public Module getModuleForFile(VirtualFile file) { return index().getModuleForFile(file); }
        @Override public boolean isValidAncestor(VirtualFile ancestor, VirtualFile file) {
            return ProjectRootAccess.owns(myProject) && ProjectRootAccess.contains(ancestor, file) && !isExcludedFile(file);
        }
        @Override public ModificationTracker getRootModificationTracker() { return ProjectRootManager.getInstance(myProject); }
    }
}
