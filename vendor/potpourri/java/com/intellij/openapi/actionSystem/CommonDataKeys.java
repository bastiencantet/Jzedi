package com.intellij.openapi.actionSystem;

import com.intellij.openapi.project.Project;
import com.intellij.psi.*;

public final class CommonDataKeys {
    public static final DataKey<PsiFile> PSI_FILE = DataKey.create("psi.File");
    public static final DataKey<PsiElement> PSI_ELEMENT = DataKey.create("psi.Element");
    public static final DataKey<Project> PROJECT = DataKey.create("project");
}
