package com.intellij.openapi.ui;

import java.util.Objects;
import javax.swing.Icon;

public abstract class MessageDialogBuilder<T extends MessageDialogBuilder<T>> {
    public static final Companion Companion = new Companion();
    protected final String title;
    protected final String message;
    protected String acceptText;
    protected String cancelText;
    protected Icon icon = Messages.getQuestionIcon();

    protected MessageDialogBuilder(String title, String message, String acceptText, String cancelText) {
        this.title = Objects.requireNonNull(title);
        this.message = Objects.requireNonNull(message);
        this.acceptText = acceptText;
        this.cancelText = cancelText;
    }

    protected abstract T self();

    public T yesText(String text) {
        acceptText = Objects.requireNonNull(text);
        return self();
    }

    public T noText(String text) {
        cancelText = Objects.requireNonNull(text);
        return self();
    }

    public T icon(Icon image) {
        icon = image;
        return self();
    }

    public static OkCancelDialogBuilder okCancel(String title, String message) {
        return Companion.okCancel(title, message);
    }

    public static final class Companion {
        private Companion() {}

        public OkCancelDialogBuilder okCancel(String title, String message) {
            return new OkCancelDialogBuilder(title, message);
        }
    }
}
