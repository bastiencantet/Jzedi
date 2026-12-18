package com.intellij.codeInspection;

import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.psi.PsiFile;
import java.util.Objects;

public final class LocalInspectionToolSession extends UserDataHolderBase {
    private final PsiFile file;
    private final TextRange priorityRange;
    private final TextRange restrictRange;
    private final HighlightSeverity minimumSeverity;

    public LocalInspectionToolSession(PsiFile file, TextRange priorityRange, TextRange restrictRange,
                                      HighlightSeverity minimumSeverity) {
        this.file = Objects.requireNonNull(file);
        this.priorityRange = Objects.requireNonNull(priorityRange);
        this.restrictRange = Objects.requireNonNull(restrictRange);
        this.minimumSeverity = minimumSeverity;
    }

    public PsiFile getFile() { return file; }
    public TextRange getPriorityRange() { return priorityRange; }
    public TextRange getRestrictRange() { return restrictRange; }
    public HighlightSeverity getMinimumSeverity() { return minimumSeverity; }
}
