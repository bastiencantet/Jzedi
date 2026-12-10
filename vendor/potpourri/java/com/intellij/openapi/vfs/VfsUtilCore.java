package com.intellij.openapi.vfs;

import java.io.IOException;

public final class VfsUtilCore {
    private VfsUtilCore() {}

    public static String loadText(VirtualFile file) throws IOException {
        return new String(file.contentsToByteArray(), file.getCharset());
    }

    public static VirtualFile findContainingDirectory(VirtualFile file, CharSequence name) {
        for (var directory = file.getParent(); directory != null; directory = directory.getParent()) {
            if (name.toString().contentEquals(directory.getNameSequence())) return directory;
        }
        return null;
    }
}
