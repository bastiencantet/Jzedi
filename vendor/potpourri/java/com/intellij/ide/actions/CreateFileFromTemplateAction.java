package com.intellij.ide.actions;

import com.intellij.ide.fileTemplates.FileTemplate;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiFile;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.Icon;

public abstract class CreateFileFromTemplateAction extends CreateFromTemplateAction<PsiFile> {
    protected CreateFileFromTemplateAction() {}

    public CreateFileFromTemplateAction(String text, String description, Icon icon) {
        super(text, description, icon);
    }

    public CreateFileFromTemplateAction(Supplier<String> text, Supplier<String> description, Icon icon) {
        super(text, description, icon);
    }

    @Override public boolean startInWriteAction() { return false; }

    @Override protected PsiFile createFile(String name, String templateName, PsiDirectory directory) {
        return requireCreationBackend(directory);
    }

    protected PsiFile createFileFromTemplate(String name, FileTemplate template, PsiDirectory directory) {
        return requireCreationBackend(directory);
    }

    public static PsiFile createFileFromTemplate(String name, FileTemplate template, PsiDirectory directory,
                                                 String defaultTemplateProperty, boolean openFile) {
        return requireCreationBackend(directory);
    }

    public static PsiFile createFileFromTemplate(String name, FileTemplate template, PsiDirectory directory,
                                                 String defaultTemplateProperty, boolean openFile,
                                                 Map<String, String> liveTemplateDefaultValues) {
        return requireCreationBackend(directory);
    }

    private static PsiFile requireCreationBackend(PsiDirectory directory) {
        if (directory == null || !directory.isValid()) return null;
        throw new UnsupportedOperationException("Creating files from templates requires a project file creation backend");
    }
}
