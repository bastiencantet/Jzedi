package org.jetbrains.yaml.psi;

import com.intellij.psi.PsiElement;

public interface YAMLKeyValue extends YAMLPsiElement {
    PsiElement getKey();
    String getKeyText();
    YAMLValue getValue();
    String getValueText();
    YAMLMapping getParentMapping();
    void setValue(YAMLValue value);
}
