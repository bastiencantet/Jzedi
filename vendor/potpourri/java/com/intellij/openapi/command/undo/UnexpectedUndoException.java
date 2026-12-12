package com.intellij.openapi.command.undo;

public final class UnexpectedUndoException extends Exception {
    public UnexpectedUndoException(String message) { super(message); }
}
