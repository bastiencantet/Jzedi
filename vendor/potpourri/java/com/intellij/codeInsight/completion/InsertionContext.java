package com.intellij.codeInsight.completion;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import java.util.Objects;

public class InsertionContext {
    public static final OffsetKey TAIL_OFFSET = OffsetKey.create("tailOffset");

    private final OffsetMap offsets;
    private final char completionChar;
    private final LookupElement[] elements;
    private final PsiFile file;
    private final Editor editor;
    private boolean addCompletionChar;
    private Runnable laterRunnable;

    public InsertionContext(OffsetMap offsets, char completionChar, LookupElement[] elements, PsiFile file,
                            Editor editor, boolean addCompletionChar) {
        this.offsets = Objects.requireNonNull(offsets);
        this.completionChar = completionChar;
        this.elements = Objects.requireNonNull(elements);
        this.file = Objects.requireNonNull(file);
        this.editor = Objects.requireNonNull(editor);
        this.addCompletionChar = addCompletionChar;
        if (offsets.getDocument() != editor.getDocument())
            throw new IllegalArgumentException("Completion offsets belong to a different document");
    }

    public void setTailOffset(int offset) { offsets.addOffset(TAIL_OFFSET, offset); }
    public int getTailOffset() { return offsets.getOffset(TAIL_OFFSET); }
    public PsiFile getFile() { return file; }
    public Editor getEditor() { return editor; }
    public Document getDocument() { return editor.getDocument(); }
    public Project getProject() { return Objects.requireNonNull(file.getProject()); }
    public void commitDocument() { PsiDocumentManager.getInstance(getProject()).commitDocument(getDocument()); }
    public int getOffset(OffsetKey key) { return offsets.getOffset(key); }
    public OffsetMap getOffsetMap() { return offsets; }

    public OffsetKey trackOffset(int offset, boolean movableToRight) {
        var key = OffsetKey.create("trackedOffset", movableToRight);
        offsets.addOffset(key, offset);
        return key;
    }

    public int getStartOffset() { return offsets.getOffset(CompletionInitializationContext.START_OFFSET); }
    public int getSelectionEndOffset() { return offsets.getOffset(CompletionInitializationContext.SELECTION_END_OFFSET); }
    public char getCompletionChar() { return completionChar; }
    public LookupElement[] getElements() { return elements; }
    public Runnable getLaterRunnable() { return laterRunnable; }
    public void setLaterRunnable(Runnable laterRunnable) { this.laterRunnable = laterRunnable; }
    public void setAddCompletionChar(boolean value) { addCompletionChar = value; }
    public boolean shouldAddCompletionChar() { return addCompletionChar; }

    public static boolean shouldAddCompletionChar(char value) {
        return !com.intellij.codeInsight.lookup.LookupEvent.isSpecialCompletionChar(value);
    }

    public InsertionContext forkByOffsetMap() {
        return new InsertionContext(offsets.copyOffsets(getDocument()), completionChar, elements, file, editor, addCompletionChar);
    }
}
