package com.intellij.openapi.command.undo;

public interface UndoableAction {
    void undo() throws UnexpectedUndoException;
    void redo() throws UnexpectedUndoException;
    default long getPerformedNanoTime() { return 0; }
    default void setPerformedNanoTime(long time) {}
    DocumentReference[] getAffectedDocuments();
    boolean isGlobal();
}
