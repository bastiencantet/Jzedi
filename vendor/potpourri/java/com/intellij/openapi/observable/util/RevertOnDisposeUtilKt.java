package com.intellij.openapi.observable.util;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import javax.swing.event.DocumentListener;
import javax.swing.text.Document;

public final class RevertOnDisposeUtilKt {
    private RevertOnDisposeUtilKt() {}

    public static void addDocumentListener(Document document, Disposable parent, DocumentListener listener) {
        document.addDocumentListener(listener);
        if (!Disposer.tryRegister(parent, () -> document.removeDocumentListener(listener)))
            document.removeDocumentListener(listener);
    }
}
