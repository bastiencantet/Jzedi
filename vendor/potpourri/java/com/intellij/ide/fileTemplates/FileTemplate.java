package com.intellij.ide.fileTemplates;

/** File template metadata and source text. */
public interface FileTemplate {
    String getName();
    String getExtension();
    String getText();
}
