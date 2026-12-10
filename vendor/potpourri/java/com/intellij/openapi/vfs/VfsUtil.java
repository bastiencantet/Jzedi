package com.intellij.openapi.vfs;

import java.util.Arrays;
import java.util.List;

public final class VfsUtil {
    private VfsUtil() {}
    public static void saveText(VirtualFile file, String text) throws java.io.IOException {
        if (!(file instanceof com.intellij.testFramework.LightVirtualFile memoryFile))
            throw new java.io.IOException("The bridge can write only temporary virtual files");
        if (text.length() > 1048576) throw new java.io.IOException("Temporary file exceeds bridge limits");
        memoryFile.setContent(VfsUtil.class, text, true);
        potpourri.WindowPool.uiChangeNotifier().run();
    }

    public static void markDirtyAndRefresh(boolean async, boolean recursive, boolean reloadChildren,
                                           VirtualFile... files) {
        // Local metadata and children are read on demand.
        markDirty(recursive, reloadChildren, files);
    }

    public static List<VirtualFile> markDirty(boolean recursive, boolean reloadChildren, VirtualFile... files) {
        // Metadata is queried on demand. Only the supplied roots need to be refreshed.
        return Arrays.stream(files).distinct().toList();
    }
}
