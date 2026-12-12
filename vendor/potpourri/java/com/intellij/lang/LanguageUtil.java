package com.intellij.lang;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.LanguageFileType;
import java.util.Objects;

public final class LanguageUtil {
    private LanguageUtil() {}

    public static Language getFileTypeLanguage(FileType type) {
        return Objects.requireNonNull(type) instanceof LanguageFileType languageType
                ? languageType.getLanguage() : null;
    }
}
