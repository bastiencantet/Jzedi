package com.intellij.util;

import com.intellij.lang.LightTreeEdit;
import com.intellij.openapi.editor.Document;
import java.util.Objects;

public final class DocumentUtil {
    private DocumentUtil() {}

    public static void executeInBulk(Document document, Runnable operation) {
        executeInBulk(document, true, operation);
    }

    public static void executeInBulk(Document document, boolean bulk, Runnable operation) {
        Objects.requireNonNull(operation);
        boolean previous = document.isInBulkUpdate();
        if (previous == bulk) {
            // An unchanged batching flag does not change the command's document boundary.
            LightTreeEdit.run(null, document, operation);
            return;
        }
        document.setInBulkUpdate(bulk);
        try {
            LightTreeEdit.run(null, document, operation);
        } finally {
            document.setInBulkUpdate(previous);
        }
    }
}
