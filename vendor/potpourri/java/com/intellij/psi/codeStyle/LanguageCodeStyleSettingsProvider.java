package com.intellij.psi.codeStyle;

import com.intellij.lang.Language;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public abstract class LanguageCodeStyleSettingsProvider extends CodeStyleSettingsProvider implements LanguageCodeStyleProvider {
    public static final ExtensionPointName<LanguageCodeStyleSettingsProvider> EP_NAME =
            new ExtensionPointName<>("com.intellij.langCodeStyleSettingsProvider", LanguageCodeStyleSettingsProvider.class);

    public enum SettingsType {
        BLANK_LINES_SETTINGS, SPACING_SETTINGS, WRAPPING_AND_BRACES_SETTINGS, INDENT_SETTINGS, COMMENTER_SETTINGS,
        LANGUAGE_SPECIFIC
    }

    public static List<LanguageCodeStyleSettingsProvider> getAllProviders() { return EP_NAME.getExtensionList(); }
    @Override public abstract Language getLanguage();
    public abstract String getCodeSample(SettingsType type);
    public int getRightMargin(SettingsType type) { return type == SettingsType.WRAPPING_AND_BRACES_SETTINGS ? 30 : -1; }
    public String getLanguageName() { return getLanguage().getDisplayName(); }
    public String getFileExt() {
        var fileType = getLanguage().getAssociatedFileType();
        return fileType == null ? "txt" : fileType.getDefaultExtension();
    }

    public PsiFile createFileFromText(Project project, String text) {
        var language = getLanguage();
        var type = language.getAssociatedFileType();
        if (type == null) throw new IllegalStateException("No file type for " + language.getID());
        return PsiFileFactory.getInstance(project).createFileFromText("sample." + getFileExt(), type, text);
    }

    @Override public CommonCodeStyleSettings getDefaultCommonSettings() {
        var settings = new CommonCodeStyleSettings(getLanguage());
        customizeDefaults(settings, settings.initIndentOptions());
        return settings;
    }

    protected void customizeDefaults(CommonCodeStyleSettings settings, CommonCodeStyleSettings.IndentOptions options) {
        Objects.requireNonNull(settings);
        Objects.requireNonNull(options);
    }

    public static CommonCodeStyleSettings getDefaultCommonSettings(Language language) {
        var provider = forLanguage(language);
        return provider == null ? null : provider.getDefaultCommonSettings();
    }

    public static LanguageCodeStyleSettingsProvider forLanguage(Language language) {
        return EP_NAME.findFirstSafe(provider -> provider.getLanguage() == language);
    }

    public static LanguageCodeStyleSettingsProvider findUsingBaseLanguage(Language language) {
        for (var candidate = language; candidate != null; candidate = candidate.getBaseLanguage()) {
            var provider = forLanguage(candidate);
            if (provider != null) return provider;
        }
        return null;
    }

    public List<Language> getApplicableLanguages() { return getLanguagesWithCodeStyleSettings(); }
    public static List<Language> getLanguagesWithCodeStyleSettings() {
        return getAllProviders().stream().filter(LanguageCodeStyleSettingsProvider::hasSettingsPage)
                .map(LanguageCodeStyleSettingsProvider::getLanguage).distinct()
                .sorted(java.util.Comparator.comparing(Language::getDisplayName)).toList();
    }

    @Override public Set<String> getSupportedFields() {
        return java.util.Arrays.stream(CommonCodeStyleSettings.class.getFields())
                .filter(field -> !java.lang.reflect.Modifier.isStatic(field.getModifiers()))
                .map(java.lang.reflect.Field::getName).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
