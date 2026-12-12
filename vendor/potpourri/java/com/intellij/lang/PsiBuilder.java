package com.intellij.lang;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolder;

/** The portion of the PSI builder contract used to hand a completed tree to its caller. */
public interface PsiBuilder extends UserDataHolder {
    Project getProject();
    ASTNode getTreeBuilt();
}
