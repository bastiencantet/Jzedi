package com.intellij.psi.codeStyle;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;

public abstract class FileIndentOptionsProvider {
    public static final ExtensionPointName<FileIndentOptionsProvider> EP_NAME =
            new ExtensionPointName<>("com.intellij.fileIndentOptionsProvider", FileIndentOptionsProvider.class);

    public CommonCodeStyleSettings.IndentOptions getIndentOptions(CodeStyleSettings settings, PsiFile file) { return null; }

    public CommonCodeStyleSettings.IndentOptions getIndentOptions(Project project, CodeStyleSettings settings, VirtualFile file) {
        var document = com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().getCachedDocument(file);
        if (document == null) return null;
        var psi = com.intellij.psi.PsiDocumentManager.getInstance(project).getPsiFile(document);
        return psi == null ? null : getIndentOptions(settings, psi);
    }

    public boolean useOnFullReformat() { return true; }
    public final boolean isAllowed(boolean fullReformat) { return !fullReformat || useOnFullReformat(); }

    protected static void notifyIndentOptionsChanged(Project project, VirtualFile file) {
        CodeStyleSettingsManager.getInstance(project).getCurrentSettings().getModificationTracker().incModificationCount();
    }

    protected static void notifyIndentOptionsChanged(Project project) { notifyIndentOptionsChanged(project, null); }
}
