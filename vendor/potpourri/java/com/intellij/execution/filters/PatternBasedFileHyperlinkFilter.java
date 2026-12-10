package com.intellij.execution.filters;

import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import java.util.List;

public class PatternBasedFileHyperlinkFilter implements Filter, DumbAware {
    private final Project project;
    private final PatternBasedFileHyperlinkRawDataFinder finder;

    public PatternBasedFileHyperlinkFilter(Project project, String baseDirectory,
                                          PatternBasedFileHyperlinkRawDataFinder finder) {
        this.project = project;
        this.finder = finder;
    }

    public List<FileHyperlinkRawData> parse(String line) { return finder.find(line); }

    public Result applyFilter(String line, int entireLength) {
        if (project.isDisposed()) return null;
        int offset = entireLength - line.length();
        var paths = parse(line);
        if (paths.isEmpty()) return null;
        var attributes = new TextAttributes();
        attributes.setFontType(java.awt.Font.BOLD);
        var highlights = paths.stream().map(path -> new ResultItem(offset + path.getHyperlinkStartInd(),
                offset + path.getHyperlinkEndInd(), null, attributes)).toList();
        var result = new Result(highlights);
        result.setNextAction(NextAction.CONTINUE_FILTERING);
        return result;
    }
}
