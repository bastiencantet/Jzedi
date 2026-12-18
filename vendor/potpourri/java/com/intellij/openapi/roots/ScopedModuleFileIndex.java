package com.intellij.openapi.roots;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileFilter;
import java.util.List;

final class ScopedModuleFileIndex implements ModuleFileIndex {
    private final Module module;

    ScopedModuleFileIndex(Module module) { this.module = module; }

    private boolean live() { return !module.isDisposed() && ProjectRootAccess.owns(module.getProject()); }
    private ProjectFileIndex index() { return ProjectFileIndex.getInstance(module.getProject()); }

    @Override public boolean isInContent(VirtualFile file) {
        return live() && index().getModulesForFile(file, true).contains(module);
    }
    @Override public boolean isInSourceContent(VirtualFile file) { return isInContent(file) && index().isInSourceContent(file); }
    @Override public boolean isInTestSourceContent(VirtualFile file) { return isInContent(file) && index().isInTestSourceContent(file); }

    @Override public boolean iterateContent(ContentIterator iterator, VirtualFileFilter filter) {
        if (!live()) return true;
        return ProjectRootAccess.iterate(List.of(ModuleRootManager.getInstance(module).getContentRoots()), iterator, filter, this::isInContent);
    }

    @Override public boolean iterateContentUnderDirectory(VirtualFile directory, ContentIterator iterator, VirtualFileFilter filter) {
        if (directory == null || !directory.isDirectory() || !isInContent(directory)) return true;
        return ProjectRootAccess.iterate(List.of(directory), iterator, filter, this::isInContent);
    }

    @Override public List<OrderEntry> getOrderEntriesForFile(VirtualFile file) {
        return live() ? index().getOrderEntriesForFile(file).stream().filter(entry -> entry.getOwnerModule() == module).toList() : List.of();
    }
}
