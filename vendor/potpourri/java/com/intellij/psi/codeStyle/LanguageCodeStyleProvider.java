package com.intellij.psi.codeStyle;

import com.intellij.lang.Language;
import java.util.Set;

public interface LanguageCodeStyleProvider {
    static LanguageCodeStyleProvider forLanguage(Language language) {
        return LanguageCodeStyleSettingsProvider.forLanguage(language);
    }

    static LanguageCodeStyleProvider findUsingBaseLanguage(Language language) {
        return LanguageCodeStyleSettingsProvider.findUsingBaseLanguage(language);
    }

    Language getLanguage();
    CommonCodeStyleSettings getDefaultCommonSettings();
    Set<String> getSupportedFields();
    default boolean usesCommonKeepLineBreaks() { return false; }
    default boolean useBaseLanguageCommonSettings() { return false; }

    default boolean canInsertSpaceInLineComment(String prefix) {
        return !prefix.isBlank() && Character.isLetterOrDigit(prefix.charAt(0));
    }
}
