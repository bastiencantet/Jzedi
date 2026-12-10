package com.intellij.ide.actions;

import javax.swing.Icon;

/** Dialog configuration used by template actions. */
public final class CreateFileFromTemplateDialog {
    private CreateFileFromTemplateDialog() {}

    public interface Builder {
        Builder setTitle(String title);
        Builder setDefaultText(String text);
        Builder addKind(String label, Icon icon, String templateName);
    }
}
