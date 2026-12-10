package com.intellij.openapi.vfs;

import java.util.Arrays;
import java.util.List;

public final class VfsUtil {
    private VfsUtil() {}
    public static List<VirtualFile> markDirty(boolean recursive, boolean reloadChildren, VirtualFile... files) {
        // Metadata is queried on demand. Only the supplied roots need to be refreshed.
        return Arrays.stream(files).distinct().toList();
    }
}
