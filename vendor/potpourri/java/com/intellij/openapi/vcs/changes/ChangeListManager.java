package com.intellij.openapi.vcs.changes;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

/** A project service backed by the host's read-only working-tree snapshot. */
public class ChangeListManager {
    private final Supplier<List<Path>> paths;

    public ChangeListManager(Project project) { this.paths = List::of; }

    public ChangeListManager(Supplier<List<Path>> paths) {
        this.paths = paths;
    }

    public static ChangeListManager getInstance(Project project) {
        return project.getService(ChangeListManager.class);
    }

    public LocalChangeList getDefaultChangeList() {
        return new LocalChangeList(getAffectedFiles().stream().map(Change::new).toList());
    }

    public List<VirtualFile> getAffectedFiles() {
        var vfs = VirtualFileManager.getInstance();
        return paths.get().stream().map(vfs::findFileByNioPath)
                .filter(file -> file != null && !file.isDirectory()).toList();
    }
}
