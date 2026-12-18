package com.intellij.application.options;

import com.intellij.lang.Language;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.codeStyle.CodeStyleSettings;
import com.intellij.psi.codeStyle.CodeStyleSettingsManager;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings.IndentOptions;
import com.intellij.psi.codeStyle.CustomCodeStyleSettings;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

public final class CodeStyle {
    private CodeStyle() {}

    public static CodeStyleSettings getSettings(Project project) {
        return CodeStyleSettingsManager.getInstance(Objects.requireNonNull(project)).getCurrentSettings();
    }

    public static CodeStyleSettings getDefaultSettings() { return CodeStyleSettingsManager.getInstance().getCurrentSettings(); }
    public static CodeStyleSettings getProjectOrDefaultSettings(Project project) {
        return project == null ? getDefaultSettings() : getSettings(project);
    }

    public static CodeStyleSettings getSettings(Project project, VirtualFile file) {
        Objects.requireNonNull(file);
        return getSettings(project);
    }

    public static CodeStyleSettings getSettings(PsiFile file) { return getSettings(file.getProject()); }

    public static PsiFile getSettingsPsi(PsiFile file) {
        var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<PsiFile, Boolean>());
        for (var candidate = file; candidate != null && seen.add(candidate);
             candidate = candidate.getUserData(PsiFileFactory.ORIGINAL_FILE)) {
            var virtualFile = candidate.getVirtualFile();
            if (virtualFile != null && virtualFile.isInLocalFileSystem()) return candidate;
        }
        return null;
    }

    public static CodeStyleSettings getSettings(Project project, Document document) {
        Objects.requireNonNull(document);
        return getProjectOrDefaultSettings(project);
    }

    public static CodeStyleSettings getSettings(Editor editor) { return getSettings(editor.getProject(), editor.getDocument()); }

    public static CommonCodeStyleSettings getLanguageSettings(PsiFile file) { return getLanguageSettings(file, file.getLanguage()); }
    public static CommonCodeStyleSettings getLanguageSettings(PsiFile file, Language language) {
        return getSettings(file).getCommonSettings(language);
    }

    public static CommonCodeStyleSettings getLanguageSettings(Editor editor) {
        var project = editor.getProject();
        var file = project == null ? null : PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument());
        return file == null ? getSettings(editor).getCommonSettings(Language.ANY) : getLanguageSettings(file);
    }

    public static <T extends CustomCodeStyleSettings> T getCustomSettings(PsiFile file, Class<T> type) {
        return getSettings(file).getCustomSettings(type);
    }

    public static IndentOptions getIndentOptions(PsiFile file) { return getSettings(file).getIndentOptionsByFile(file); }
    public static IndentOptions getIndentOptions(Project project, VirtualFile file) {
        return getProjectOrDefaultSettings(project).getIndentOptionsByFile(project, file, null);
    }
    public static IndentOptions getIndentOptions(Project project, Document document) {
        return getSettings(project, document).getIndentOptionsByDocument(project, document);
    }
    public static int getIndentSize(PsiFile file) { return getIndentOptions(file).INDENT_SIZE; }

    public static boolean usesOwnSettings(Project project) { return CodeStyleSettingsManager.getInstance(project).USE_PER_PROJECT_SETTINGS; }
    public static void setMainProjectSettings(Project project, CodeStyleSettings settings) {
        var manager = CodeStyleSettingsManager.getInstance(project);
        manager.setMainProjectCodeStyle(Objects.requireNonNull(settings));
        manager.USE_PER_PROJECT_SETTINGS = true;
    }

    public static void setTemporarySettings(Project project, CodeStyleSettings settings) {
        CodeStyleSettingsManager.getInstance(project).setTemporarySettings(settings);
    }
    public static void dropTemporarySettings(Project project) { CodeStyleSettingsManager.getInstance(project).dropTemporarySettings(); }

    public static void runWithLocalSettings(Project project, CodeStyleSettings settings, Runnable operation) {
        CodeStyleSettingsManager.getInstance(project).runWithLocalSettings(settings, operation);
    }
    public static void runWithLocalSettings(Project project, CodeStyleSettings settings, Consumer<? super CodeStyleSettings> operation) {
        CodeStyleSettingsManager.getInstance(project).runWithLocalSettings(settings, operation);
    }
    public static <T> T computeWithLocalSettings(Project project, CodeStyleSettings settings,
                                                 Function<? super CodeStyleSettings, T> operation) {
        return CodeStyleSettingsManager.getInstance(project).computeWithLocalSettings(settings, operation);
    }
    public static void doWithTemporarySettings(Project project, CodeStyleSettings settings, Runnable operation) {
        CodeStyleSettingsManager.getInstance(project).doWithTemporarySettings(settings, operation);
    }
    public static void doWithTemporarySettings(Project project, CodeStyleSettings settings, Consumer<? super CodeStyleSettings> operation) {
        CodeStyleSettingsManager.getInstance(project).doWithTemporarySettings(settings, operation);
    }

    public static CodeStyleSettings createTestSettings() { return createTestSettings(getDefaultSettings()); }
    public static CodeStyleSettings createTestSettings(CodeStyleSettings settings) { return CodeStyleSettingsManager.createTestSettings(settings); }
}
