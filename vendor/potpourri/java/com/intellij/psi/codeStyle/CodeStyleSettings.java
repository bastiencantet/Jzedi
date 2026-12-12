package com.intellij.psi.codeStyle;

import com.intellij.openapi.fileTypes.FileType;

/** Fallback settings used when the host has not supplied a language override. */
public class CodeStyleSettings {
    public int getTabSize(FileType fileType) { return 4; }
}
