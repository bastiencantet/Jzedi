package com.intellij.openapi.fileTypes;

import com.intellij.openapi.application.ApplicationManager;

public final class FileTypeManager extends FileTypeRegistry {
    public static FileTypeManager getInstance() {
        return ApplicationManager.getApplication().getService(FileTypeManager.class);
    }

    @Override public LanguageFileType findFileTypeByLanguage(com.intellij.lang.Language language) {
        for (var type : BuiltInLanguageTypes.TYPES)
            if (type.getLanguage() == language) return type;
        return null;
    }

    private static final class BuiltInLanguageTypes {
        private static final java.util.List<LanguageFileType> TYPES = java.util.List.of(
                PlainTextFileType.INSTANCE, com.intellij.ide.highlighter.JavaFileType.INSTANCE,
                com.intellij.json.JsonFileType.INSTANCE, org.jetbrains.yaml.YAMLFileType.YML,
                com.intellij.ide.highlighter.XmlFileType.INSTANCE, com.intellij.ide.highlighter.HtmlFileType.INSTANCE);
    }

    @Override public FileType getFileTypeByFileName(String name) {
        FileType actionType = potpourri.ActionQueue.declaredFileType(name);
        if (actionType != null) return actionType;
        return switch (com.intellij.lang.Language.forFileName(name).getID()) {
            case "JAVA" -> com.intellij.ide.highlighter.JavaFileType.INSTANCE;
            case "JSON" -> com.intellij.json.JsonFileType.INSTANCE;
            case "XML" -> com.intellij.ide.highlighter.XmlFileType.INSTANCE;
            case "yaml" -> org.jetbrains.yaml.YAMLFileType.YML;
            default -> UnknownFileType.INSTANCE;
        };
    }
}
