package com.intellij.ide.structureView;

import com.intellij.openapi.editor.Editor;
import com.intellij.psi.PsiElement;
import java.util.Collection;
import java.util.List;

public interface StructureViewExtension {
    Class<? extends PsiElement> getType();
    StructureViewTreeElement[] getChildren(PsiElement element);
    Object getCurrentEditorElement(Editor editor, PsiElement element);
    default void filterChildren(Collection<StructureViewTreeElement> baseChildren, List<StructureViewTreeElement> extensionChildren) {}
}
