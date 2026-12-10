package com.intellij.diff;

import com.intellij.diff.contents.FileContent;
import com.intellij.diff.requests.ContentDiffRequest;
import com.intellij.diff.requests.DiffRequest;
import com.intellij.openapi.project.Project;
import potpourri.WindowPool;

public final class DiffManager {
    private static final DiffManager INSTANCE = new DiffManager();

    private DiffManager() {}

    public static DiffManager getInstance() { return INSTANCE; }

    public void showDiff(Project project, DiffRequest request) {
        showDiff(project, request, DiffDialogHints.DEFAULT);
    }

    public void showDiff(Project project, DiffRequest request, DiffDialogHints hints) {
        if (request instanceof ContentDiffRequest content
                && content.getContents().size() == 2 && content.getContentTitles().size() == 2
                && content.getContents().get(0) instanceof FileContent left
                && content.getContents().get(1) instanceof FileContent right) {
            var titles = content.getContentTitles();
            WindowPool.showComparison(project, content.getTitle(), titles.get(0), left.getText(),
                    titles.get(1), right.getText());
            return;
        }
        throw new UnsupportedOperationException("This window can compare two file snapshots");
    }
}
