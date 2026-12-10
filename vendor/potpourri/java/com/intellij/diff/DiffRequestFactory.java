package com.intellij.diff;

import com.intellij.diff.contents.DiffContent;
import com.intellij.diff.contents.FileContent;
import com.intellij.diff.requests.ContentDiffRequest;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

public final class DiffRequestFactory {
    private static final DiffRequestFactory INSTANCE = new DiffRequestFactory();

    private DiffRequestFactory() {}

    public static DiffRequestFactory getInstance() { return INSTANCE; }

    public ContentDiffRequest createFromFiles(Project project, VirtualFile left, VirtualFile right) {
        try {
            var contents = List.<DiffContent>of(new FileContent(left), new FileContent(right));
            var titles = List.of(left.getName(), right.getName());
            return new ContentDiffRequest() {
                @Override public String getTitle() { return "Compare files"; }
                @Override public List<DiffContent> getContents() { return contents; }
                @Override public List<String> getContentTitles() { return titles; }
            };
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not read the comparison files", failure);
        }
    }
}
