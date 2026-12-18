package com.intellij.codeInsight.completion;

import com.intellij.openapi.editor.Editor;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import java.util.Objects;

public final class CompletionParameters {
    private final PsiElement position;
    private final PsiFile originalFile;
    private final CompletionType type;
    private final int offset;
    private final int invocationCount;
    private final Editor editor;
    private final CompletionProcess process;
    private boolean testingMode;
    private boolean onlyNotImported;

    public CompletionParameters(PsiElement position, PsiFile originalFile, CompletionType type, int offset,
                                int invocationCount, Editor editor, CompletionProcess process) {
        this.position = Objects.requireNonNull(position);
        this.originalFile = Objects.requireNonNull(originalFile);
        this.type = Objects.requireNonNull(type);
        this.editor = Objects.requireNonNull(editor);
        this.process = Objects.requireNonNull(process);
        if (!position.isValid() || !originalFile.isValid()) throw new IllegalArgumentException("Invalid completion PSI");
        if (!position.getTextRange().containsInclusive(offset)) throw new IllegalArgumentException("Offset is outside the completion position");
        this.offset = offset;
        this.invocationCount = invocationCount;
    }

    public PsiElement getPosition() { return position; }
    public PsiElement getOriginalPosition() { return originalFile.findElementAt(position.getTextRange().getStartOffset()); }
    public PsiFile getOriginalFile() { return originalFile; }
    public CompletionType getCompletionType() { return type; }
    public int getOffset() { return offset; }
    public int getInvocationCount() { return invocationCount; }
    public Editor getEditor() { return editor; }
    public CompletionProcess getProcess() { return process; }
    public boolean isAutoPopup() { return invocationCount == 0; }
    public boolean isExtendedCompletion() { return type == CompletionType.BASIC && invocationCount >= 2; }
    public boolean isTestingMode() { return testingMode; }
    public void setIsTestingMode(boolean value) { testingMode = value; }
    public boolean isCompleteOnlyNotImported() { return onlyNotImported; }
    public void setCompleteOnlyNotImported(boolean value) { onlyNotImported = value; }

    public CompletionParameters withPosition(PsiElement position, int offset) {
        return copy(position, offset, type, invocationCount);
    }

    public CompletionParameters withType(CompletionType type) { return copy(position, offset, type, invocationCount); }
    public CompletionParameters withInvocationCount(int count) { return copy(position, offset, type, count); }

    private CompletionParameters copy(PsiElement position, int offset, CompletionType type, int count) {
        var copy = new CompletionParameters(position, originalFile, type, offset, count, editor, process);
        copy.testingMode = testingMode;
        copy.onlyNotImported = onlyNotImported;
        return copy;
    }
}
