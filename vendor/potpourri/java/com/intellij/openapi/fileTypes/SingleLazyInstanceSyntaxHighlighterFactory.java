package com.intellij.openapi.fileTypes;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.Objects;

public abstract class SingleLazyInstanceSyntaxHighlighterFactory extends SyntaxHighlighterFactory {
    private SyntaxHighlighter highlighter;

    @Override public final synchronized SyntaxHighlighter getSyntaxHighlighter(Project project, VirtualFile file) {
        if (highlighter == null) highlighter = Objects.requireNonNull(createHighlighter());
        return highlighter;
    }

    protected abstract SyntaxHighlighter createHighlighter();
}
