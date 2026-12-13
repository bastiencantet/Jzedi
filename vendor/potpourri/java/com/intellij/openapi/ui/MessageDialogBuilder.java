package com.intellij.openapi.ui;

import com.intellij.openapi.project.Project;
import potpourri.Bridge;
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

    public static YesNo yesNo(String title, String message) {
        return Companion.yesNo(title, message);
    }

    public static YesNo yesNo(String title, String message, Icon icon) {
        return Companion.yesNo(title, message, icon);
    }

    public static final class YesNo extends MessageDialogBuilder<YesNo> {
        public YesNo(String title, String message) { super(title, message, "Yes", "No"); }

        @Override protected YesNo self() { return this; }

        public boolean ask(Project project) {
            return Bridge.confirmMessage(project, title, message, icon, acceptText, cancelText);
        }
    }

    public static final class Companion {
        private Companion() {}

        public YesNo yesNo(String title, String message) {
            return new YesNo(title, message);
        }

        public YesNo yesNo(String title, String message, Icon icon) {
            return yesNo(title, message).icon(icon);
        }

        public OkCancelDialogBuilder okCancel(String title, String message) {
            return new OkCancelDialogBuilder(title, message);
        }
    }
}
