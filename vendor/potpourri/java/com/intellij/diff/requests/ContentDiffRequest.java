package com.intellij.diff.requests;

import com.intellij.diff.contents.DiffContent;
import java.util.List;

public abstract class ContentDiffRequest extends DiffRequest {
    public abstract List<DiffContent> getContents();
    public abstract List<String> getContentTitles();

    @Override public List<com.intellij.openapi.vfs.VirtualFile> getFilesToRefresh() {
        return getContents().stream()
                .filter(com.intellij.diff.contents.FileContent.class::isInstance)
                .map(content -> ((com.intellij.diff.contents.FileContent) content).getFile())
                .distinct().toList();
    }
}
