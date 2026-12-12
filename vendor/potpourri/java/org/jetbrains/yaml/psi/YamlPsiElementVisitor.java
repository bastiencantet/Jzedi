package org.jetbrains.yaml.psi;

import com.intellij.psi.PsiElementVisitor;

public abstract class YamlPsiElementVisitor extends PsiElementVisitor {
    public void visitDocument(YAMLDocument document) { visitElement(document); }
    public void visitKeyValue(YAMLKeyValue keyValue) { visitElement(keyValue); }
    public void visitSequenceItem(YAMLSequenceItem item) { visitElement(item); }
    public void visitValue(YAMLValue value) { visitElement(value); }
    public void visitCompoundValue(YAMLCompoundValue value) { visitValue(value); }
    public void visitMapping(YAMLMapping mapping) { visitCompoundValue(mapping); }
    public void visitSequence(YAMLSequence sequence) { visitCompoundValue(sequence); }
    public void visitScalar(YAMLScalar scalar) { visitValue(scalar); }
    public void visitQuotedText(YAMLQuotedText quoted) { visitScalar(quoted); }
}
