package com.intellij.ui;

import com.intellij.lang.Language;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.openapi.project.Project;
import java.util.Objects;

public class EditorTextFieldProviderImpl implements EditorTextFieldProvider {
    @Override public EditorTextField getEditorField(Language language, Project project,
                                                     Iterable<? extends EditorCustomization> features) {
        Objects.requireNonNull(project);
        EditorTextField.checkOwner(project);
        var fileType = Objects.requireNonNull(language).getAssociatedFileType();
        var field = new EditorTextField(EditorFactory.getInstance().createDocument(""), project,
                fileType == null ? PlainTextFileType.INSTANCE : fileType, false, false);
        field.setCustomizations(features);
        return field;
    }
}
