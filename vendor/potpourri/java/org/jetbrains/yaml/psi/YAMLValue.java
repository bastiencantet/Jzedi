package org.jetbrains.yaml.psi;

import com.intellij.psi.PsiElement;

public interface YAMLValue extends YAMLPsiElement {
    PsiElement getTag();
}
