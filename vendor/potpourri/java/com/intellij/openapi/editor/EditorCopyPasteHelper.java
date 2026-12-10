package com.intellij.openapi.editor;

public abstract class EditorCopyPasteHelper {
    public static class TooLargeContentException extends RuntimeException {
        public TooLargeContentException(int length) {
            super("Paste exceeds the snapshot limit: " + length);
        }
    }
}
