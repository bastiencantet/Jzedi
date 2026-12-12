package org.jetbrains.yaml.psi;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import java.util.Arrays;
import java.util.List;

public interface YAMLPsiElement extends PsiElement {
    @Override default void accept(PsiElementVisitor visitor) {
        if (!(visitor instanceof YamlPsiElementVisitor yaml)) {
            PsiElement.super.accept(visitor);
            return;
        }
        if (this instanceof YAMLDocument document) yaml.visitDocument(document);
        else if (this instanceof YAMLKeyValue pair) yaml.visitKeyValue(pair);
        else if (this instanceof YAMLMapping mapping) yaml.visitMapping(mapping);
        else if (this instanceof YAMLSequence sequence) yaml.visitSequence(sequence);
        else if (this instanceof YAMLSequenceItem item) yaml.visitSequenceItem(item);
        else if (this instanceof YAMLQuotedText quoted) yaml.visitQuotedText(quoted);
        else if (this instanceof YAMLScalar scalar) yaml.visitScalar(scalar);
        else if (this instanceof YAMLCompoundValue compound) yaml.visitCompoundValue(compound);
        else if (this instanceof YAMLValue value) yaml.visitValue(value);
        else PsiElement.super.accept(visitor);
    }

    default List<YAMLPsiElement> getYAMLElements() {
        return Arrays.stream(getChildren()).filter(YAMLPsiElement.class::isInstance)
                .map(YAMLPsiElement.class::cast).toList();
    }
}
