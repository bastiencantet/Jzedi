package com.intellij.openapi.command.undo;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.Key;

public final class UndoUtil {
    private static final Key<Boolean> DISABLE_UNDO = Key.create("Document.disableUndo");

    private UndoUtil() {}

    static boolean isUndoDisabled(Document document) {
        return Boolean.TRUE.equals(document.getUserData(DISABLE_UNDO));
    }

    public static void disableUndoFor(Document document) {
        document.putUserData(DISABLE_UNDO, true);
    }
}
