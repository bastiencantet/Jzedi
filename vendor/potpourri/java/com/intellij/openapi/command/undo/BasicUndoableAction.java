package com.intellij.openapi.command.undo;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.Arrays;

public abstract class BasicUndoableAction implements UndoableAction {
    private final DocumentReference[] references;
    private long performed = -1;

    public BasicUndoableAction() { this((DocumentReference[]) null); }

    public BasicUndoableAction(DocumentReference... references) {
        this.references = references == null ? null : references.clone();
    }

    public BasicUndoableAction(Document... documents) {
        this(Arrays.stream(documents).map(DocumentReferenceManager.getInstance()::create).toArray(DocumentReference[]::new));
    }

    public BasicUndoableAction(VirtualFile... files) {
        this(Arrays.stream(files).map(DocumentReferenceManager.getInstance()::create).toArray(DocumentReference[]::new));
    }

    @Override public DocumentReference[] getAffectedDocuments() { return references == null ? null : references.clone(); }
    @Override public boolean isGlobal() { return false; }
    @Override public long getPerformedNanoTime() { return performed; }
    @Override public void setPerformedNanoTime(long time) { performed = time; }
}
