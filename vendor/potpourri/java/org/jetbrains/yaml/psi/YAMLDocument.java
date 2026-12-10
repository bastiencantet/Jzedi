package org.jetbrains.yaml.psi;

public interface YAMLDocument extends YAMLPsiElement {
    YAMLValue getTopLevelValue();
}
