package com.intellij.openapi.ui;

import com.intellij.openapi.project.Project;

public final class OkCancelDialogBuilder extends MessageDialogBuilder<OkCancelDialogBuilder> {
    OkCancelDialogBuilder(String title, String message) { super(title, message, "OK", "Cancel"); }

    @Override protected OkCancelDialogBuilder self() { return this; }

    public boolean ask(Project project) {
        return Messages.confirm(project, message, title, icon, acceptText, cancelText);
    }
}
