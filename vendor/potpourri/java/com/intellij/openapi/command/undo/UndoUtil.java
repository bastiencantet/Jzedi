package com.intellij.openapi.command.undo;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFile;

public final class UndoUtil {
    private static final Key<Boolean> DISABLE_UNDO = Key.create("Document.disableUndo");

    private UndoUtil() {}

    static boolean isUndoDisabled(Document document) {
        if (Boolean.TRUE.equals(document.getUserData(DISABLE_UNDO))) return true;
        var file = FileDocumentManager.getInstance().getFile(document);
        return file != null && isUndoDisabledFor(file);
    }

    public static void disableUndoFor(Document document) {
        document.putUserData(DISABLE_UNDO, true);
    }

    public static void disableUndoFor(VirtualFile file) {
        if (file == null) throw new IllegalArgumentException("Expected a file");
        file.putUserData(DISABLE_UNDO, true);
    }

    public static boolean isUndoDisabledFor(VirtualFile file) {
        if (file == null) throw new IllegalArgumentException("Expected a file");
        return Boolean.TRUE.equals(file.getUserData(DISABLE_UNDO));
    }
}
