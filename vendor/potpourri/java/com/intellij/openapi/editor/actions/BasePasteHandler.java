package com.intellij.openapi.editor.actions;

public abstract class BasePasteHandler {
    public static boolean isContentTooLarge(int length) {
        return length > 4 * 1024 * 1024;
    }
}
