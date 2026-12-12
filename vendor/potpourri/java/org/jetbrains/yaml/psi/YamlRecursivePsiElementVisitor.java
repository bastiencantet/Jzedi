package org.jetbrains.yaml.psi;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveVisitor;

public abstract class YamlRecursivePsiElementVisitor extends YamlPsiElementVisitor implements PsiRecursiveVisitor {
    @Override public void visitElement(PsiElement element) {
        ProgressManager.checkCanceled();
        element.acceptChildren(this);
    }
}
