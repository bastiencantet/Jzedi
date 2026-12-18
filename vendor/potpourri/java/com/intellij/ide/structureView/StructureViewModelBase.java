package com.intellij.ide.structureView;

import com.intellij.ide.util.treeView.smartTree.Sorter;
import com.intellij.openapi.editor.Editor;
import com.intellij.psi.PsiFile;
import java.util.Objects;

public class StructureViewModelBase extends TextEditorBasedStructureViewModel {
    private final StructureViewTreeElement root;
    private Sorter[] sorters = Sorter.EMPTY_ARRAY;
    private Class<?>[] suitable = new Class<?>[0];

    public StructureViewModelBase(PsiFile file, Editor editor, StructureViewTreeElement root) {
        super(editor, file);
        this.root = Objects.requireNonNull(root);
    }

    public StructureViewModelBase(PsiFile file, StructureViewTreeElement root) {
        this(file, null, root);
    }

    @Override public StructureViewTreeElement getRoot() { return root; }
    public StructureViewModelBase withSorters(Sorter... value) { sorters = value.clone(); return this; }
    public StructureViewModelBase withSuitableClasses(Class<?>... value) { suitable = value.clone(); return this; }
    @Override public Sorter[] getSorters() { return sorters.clone(); }
    @Override protected Class<?>[] getSuitableClasses() { return suitable.clone(); }
}
