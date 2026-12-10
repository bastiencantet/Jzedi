package com.intellij.openapi.vfs;

import com.intellij.testFramework.LightVirtualFileBase;
import java.io.IOException;

public final class VirtualFileUtil {
    private VirtualFileUtil() {}

    public static VirtualFile originalFileOrSelf(VirtualFile file) {
        if (file instanceof LightVirtualFileBase copy && copy.getOriginalFile() != null)
            return copy.getOriginalFile();
        return file;
    }

    public static String readText(VirtualFile file) throws IOException {
        return VfsUtilCore.loadText(file);
    }
}
