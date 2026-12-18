package com.intellij.openapi.actionSystem;

import com.intellij.openapi.project.Project;
import com.intellij.psi.*;
import com.intellij.pom.Navigatable;
import com.intellij.openapi.editor.*;
import com.intellij.openapi.vfs.VirtualFile;

public class CommonDataKeys {
    public static final DataKey<Editor> EDITOR = DataKey.create("editor");
    public static final DataKey<Editor> HOST_EDITOR = DataKey.create("host.editor");
    public static final DataKey<Editor> EDITOR_EVEN_IF_INACTIVE = DataKey.create("editor.even.if.inactive");
    public static final DataKey<Caret> CARET = DataKey.create("caret");
    public static final DataKey<VirtualFile> VIRTUAL_FILE = DataKey.create("virtualFile");
    public static final DataKey<VirtualFile[]> VIRTUAL_FILE_ARRAY = DataKey.create("virtualFileArray");
    public static final DataKey<PsiFile> PSI_FILE = DataKey.create("psi.File");
    public static final DataKey<PsiElement> PSI_ELEMENT = DataKey.create("psi.Element");
    public static final DataKey<Navigatable> NAVIGATABLE = DataKey.create("navigatable");
    public static final DataKey<Navigatable[]> NAVIGATABLE_ARRAY = DataKey.create("navigatableArray");
    public static final DataKey<com.intellij.lang.Language> LANGUAGE = DataKey.create("language");
    public static final DataKey<Project> PROJECT = DataKey.create("project");
}
