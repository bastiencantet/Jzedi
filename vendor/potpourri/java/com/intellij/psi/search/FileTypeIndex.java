package com.intellij.psi.search;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.UnknownFileType;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.Processor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** File type queries over the bridge's bounded local project lookup. */
public final class FileTypeIndex {
    private FileTypeIndex() {}

    public static boolean processFiles(FileType type, Processor<? super VirtualFile> processor, GlobalSearchScope scope) {
        Objects.requireNonNull(type);
        Objects.requireNonNull(processor);
        String extension = type.getDefaultExtension();
        return FilenameIndex.processLocalEntries(scope, false, path -> true, file -> {
            FileType actual = file.getFileType();
            if (actual == type) return processor.process(file);
            if (actual == UnknownFileType.INSTANCE && !extension.isEmpty() && extension.equalsIgnoreCase(file.getExtension()))
                throw IndexNotReadyException.create("The requested file type is not bound to a local matching file");
            return true;
        });
    }

    public static Collection<VirtualFile> getFiles(FileType type, GlobalSearchScope scope) {
        var matches = new ArrayList<VirtualFile>();
        processFiles(type, file -> { matches.add(file); return true; }, scope);
        return List.copyOf(matches);
    }
}
