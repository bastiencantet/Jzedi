package com.intellij.diff;

import com.intellij.diff.contents.DiffContent;
import com.intellij.diff.contents.DocumentContent;
import com.intellij.diff.contents.EmptyContent;
import com.intellij.diff.contents.FileContent;
import com.intellij.diff.requests.ContentDiffRequest;
import com.intellij.diff.requests.DiffRequest;
import com.intellij.openapi.project.Project;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import potpourri.WindowPool;

public final class DiffManager {
    private static final DiffManager INSTANCE = new DiffManager();

    private DiffManager() {}

    public static DiffManager getInstance() { return INSTANCE; }

    public void showDiff(Project project, DiffRequest request) {
        showDiff(project, request, DiffDialogHints.DEFAULT);
    }

    static String comparisonText(DiffContent content) {
        if (content instanceof EmptyContent) return "";
        if (content instanceof FileSnapshot snapshot) return snapshot.getText();
        if (content instanceof DocumentContent text) {
            var document = text.getDocument();
            if (document.getTextLength() <= FileSnapshot.MAX_BYTES) {
                String value = document.getText();
                if (value.getBytes(StandardCharsets.UTF_8).length <= FileSnapshot.MAX_BYTES) return value;
            }
            throw new IllegalArgumentException("Comparison text exceeds 64 KiB");
        }
        if (content instanceof FileContent file) return DiffContentFactory.snapshot(file.getFile()).getText();
        throw new UnsupportedOperationException("Unsupported comparison content");
    }

    public void showDiff(Project project, DiffRequest request, DiffDialogHints hints) {
        if (request instanceof ContentDiffRequest content) {
            var sides = content.getContents();
            var titles = content.getContentTitles();
            if (sides.size() == 2 && titles.size() == 2) {
                WindowPool.showComparison(project, Objects.toString(content.getTitle(), "Compare"),
                        Objects.toString(titles.get(0), ""), comparisonText(sides.get(0)),
                        Objects.toString(titles.get(1), ""), comparisonText(sides.get(1)));
                return;
            }
        }
        throw new UnsupportedOperationException("The window viewer requires two comparison sides");
    }
}
