package com.intellij.openapi.roots;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import java.nio.file.Path;

public class ModuleRootManager {
    private final Module module;

    protected ModuleRootManager(Module module) { this.module = module; }

    public static ModuleRootManager getInstance(Module module) { return module.getService(ModuleRootManager.class); }

    public VirtualFile[] getContentRoots() {
        var path = module.getProject().getBasePath();
        var root = path == null ? null : VirtualFileManager.getInstance().findFileByNioPath(Path.of(path));
        return root == null ? VirtualFile.EMPTY_ARRAY : new VirtualFile[]{root};
    }

    public String[] getContentRootUrls() {
        return java.util.Arrays.stream(getContentRoots()).map(VirtualFile::getUrl).toArray(String[]::new);
    }

    public ModuleFileIndex getFileIndex() { return file -> false; }
}
