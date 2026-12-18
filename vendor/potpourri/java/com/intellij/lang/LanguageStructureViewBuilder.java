package com.intellij.lang;

import com.intellij.ide.structureView.StructureViewBuilder;
import com.intellij.ide.structureView.StructureViewModel;
import com.intellij.ide.structureView.TextEditorBasedStructureViewModel;
import com.intellij.ide.structureView.TreeBasedStructureViewBuilder;
import com.intellij.ide.structureView.impl.common.PsiTreeElementBase;
import com.intellij.ide.structureView.StructureViewTreeElement;
import com.intellij.openapi.editor.Editor;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.xml.XmlFile;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public final class LanguageStructureViewBuilder extends LanguageExtension<PsiStructureViewFactory> {
    public static final LanguageStructureViewBuilder INSTANCE = new LanguageStructureViewBuilder();

    private LanguageStructureViewBuilder() { super("com.intellij.lang.psiStructureViewFactory"); }
    public static LanguageStructureViewBuilder getInstance() { return INSTANCE; }

    public StructureViewBuilder getStructureViewBuilder(PsiFile file) {
        if (file == null || !file.isValid()) return null;
        var factory = forLanguage(file.getLanguage());
        if (factory != null) return factory.getStructureViewBuilder(file);
        return new TreeBasedStructureViewBuilder() {
            @Override public StructureViewModel createStructureViewModel(Editor editor) {
                return new TextEditorBasedStructureViewModel(editor, file) {
                    @Override public StructureViewTreeElement getRoot() {
                        var psi = getPsiFile();
                        return new PsiNode(psi == null ? file : psi);
                    }

                    @Override protected boolean isSuitable(PsiElement element) { return isVisible(element); }
                };
            }
            @Override public boolean isRootNodeShown() { return false; }
        };
    }

    private static boolean isVisible(PsiElement element) {
        return element instanceof PsiNamedElement || element instanceof PsiFile
                || element.getNode() != null && element.getFirstChild() != null;
    }

    private static final class PsiNode extends PsiTreeElementBase<PsiElement> {
        PsiNode(PsiElement element) { super(element); }

        @Override public String getPresentableText() {
            var element = getElement();
            if (element == null) return "";
            if (element instanceof PsiFile file) return file.getName();
            if (element instanceof PsiNamedElement named && named.getName() != null) return named.getName();
            var node = element.getNode();
            return node == null ? element.getText() : node.getElementType().toString();
        }

        @Override public Collection<StructureViewTreeElement> getChildrenBase() {
            var element = getElement();
            if (element == null) return List.of();
            if (element instanceof XmlFile xml && xml.getRootTag() != null) return List.of(new PsiNode(xml.getRootTag()));
            var children = new ArrayList<StructureViewTreeElement>();
            for (var child : element.getChildren()) if (isVisible(child)) children.add(new PsiNode(child));
            return List.copyOf(children);
        }
    }
}
