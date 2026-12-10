package org.jetbrains.yaml.psi;

import java.util.Collection;

public interface YAMLSequenceItem extends YAMLPsiElement {
    YAMLValue getValue();
    Collection<YAMLKeyValue> getKeysValues();
    int getItemIndex();
}
