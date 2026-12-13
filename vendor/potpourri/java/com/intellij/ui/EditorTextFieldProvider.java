package com.intellij.ui;

import com.intellij.lang.Language;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;

public interface EditorTextFieldProvider {
    static EditorTextFieldProvider getInstance() {
        var application = ApplicationManager.getApplication();
        var configured = application.getService(EditorTextFieldProvider.class);
        return configured == null ? application.getService(EditorTextFieldProviderImpl.class) : configured;
    }

    EditorTextField getEditorField(Language language, Project project, Iterable<? extends EditorCustomization> features);
}
