package com.intellij.util.indexing;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.Consumer;
import java.util.List;

public class DefaultFileTypeSpecificInputFilter implements FileBasedIndex.FileTypeSpecificInputFilter {
    private final List<FileType> types;
    public DefaultFileTypeSpecificInputFilter(FileType... types) { this.types = List.of(types); }
    @Override public void registerFileTypesUsedForIndexing(Consumer<? super FileType> consumer) {
        types.forEach(consumer::consume);
    }
    @Override public boolean acceptInput(VirtualFile file) { return types.contains(file.getFileType()); }
}
