package org.jetbrains.yaml.psi;

import com.intellij.psi.PsiElement;
import java.util.Arrays;
import java.util.List;

public interface YAMLPsiElement extends PsiElement {
    default List<YAMLPsiElement> getYAMLElements() {
        return Arrays.stream(getChildren()).filter(YAMLPsiElement.class::isInstance)
                .map(YAMLPsiElement.class::cast).toList();
    }
}
