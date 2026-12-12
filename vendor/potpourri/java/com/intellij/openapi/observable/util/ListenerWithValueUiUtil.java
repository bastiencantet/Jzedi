package com.intellij.openapi.observable.util;

import com.intellij.openapi.Disposable;
import com.intellij.ui.DocumentAdapter;
import java.util.Objects;
import javax.swing.event.DocumentEvent;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

public final class ListenerWithValueUiUtil {
    private ListenerWithValueUiUtil() {}

    public static void whenTextChanged(Document document, Disposable parent,
                                       Function1<? super String, Unit> listener) {
        Objects.requireNonNull(listener);
        var adapter = new DocumentAdapter() {
            @Override protected void textChanged(DocumentEvent event) {
                String value;
                try {
                    value = document.getText(0, document.getLength());
                } catch (BadLocationException failure) {
                    throw new IllegalStateException("Could not read the changed Swing document", failure);
                }
                listener.invoke(value);
            }
        };
        if (parent == null) document.addDocumentListener(adapter);
        else RevertOnDisposeUtilKt.addDocumentListener(document, parent, adapter);
    }
}
