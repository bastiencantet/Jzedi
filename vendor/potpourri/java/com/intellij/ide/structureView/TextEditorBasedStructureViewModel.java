package com.intellij.ide.structureView;

import com.intellij.ide.util.treeView.smartTree.Filter;
import com.intellij.ide.util.treeView.smartTree.Grouper;
import com.intellij.ide.util.treeView.smartTree.NodeProvider;
import com.intellij.ide.util.treeView.smartTree.ProvidingTreeModel;
import com.intellij.ide.util.treeView.smartTree.Sorter;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.event.CaretEvent;
import com.intellij.openapi.editor.event.CaretListener;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiTreeChangeAdapter;
import com.intellij.psi.PsiTreeChangeEvent;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

public abstract class TextEditorBasedStructureViewModel implements StructureViewModel, ProvidingTreeModel {
    private final Editor editor;
    private final PsiFile initialFile;
    private final Disposable subscriptions = Disposer.newDisposable("Structure model listeners");
    private final List<FileEditorPositionListener> positionListeners = new CopyOnWriteArrayList<>();
    private final List<ModelListener> modelListeners = new CopyOnWriteArrayList<>();
    private volatile boolean disposed;

    protected TextEditorBasedStructureViewModel(PsiFile file) { this(null, file); }
    protected TextEditorBasedStructureViewModel(Editor editor) { this(editor, fileFor(editor)); }

    protected TextEditorBasedStructureViewModel(Editor editor, PsiFile file) {
        this.editor = editor;
        this.initialFile = file;
        if (file != null && file.getProject() != null && !file.getProject().isDisposed()) {
            PsiManager.getInstance(file.getProject()).addPsiTreeChangeListener(new PsiTreeChangeAdapter() {
                @Override public void childrenChanged(PsiTreeChangeEvent event) {
                    var current = getPsiFile();
                    if (current != null && (event.getFile() == current || event.getFile() == initialFile)) fireModelUpdate();
                }
            }, subscriptions);
        }
        if (editor != null) {
            try {
                editor.getCaretModel().addCaretListener(new CaretListener() {
                    @Override public void caretPositionChanged(CaretEvent event) {
                        if (!disposed) positionListeners.forEach(FileEditorPositionListener::onCurrentElementChanged);
                    }
                }, subscriptions);
            } catch (UnsupportedOperationException passiveEditor) {
                // A snapshot still resolves the current editor element when queried.
            }
        }
    }

    private static PsiFile fileFor(Editor editor) {
        if (editor == null || editor.isDisposed() || editor.getProject() == null || editor.getProject().isDisposed()) return null;
        return PsiDocumentManager.getInstance(editor.getProject()).getPsiFile(editor.getDocument());
    }

    @Override public final void addEditorPositionListener(FileEditorPositionListener listener) {
        if (!disposed) positionListeners.add(Objects.requireNonNull(listener));
    }
    @Override public final void removeEditorPositionListener(FileEditorPositionListener listener) { positionListeners.remove(listener); }
    @Override public void addModelListener(ModelListener listener) { if (!disposed) modelListeners.add(Objects.requireNonNull(listener)); }
    @Override public void removeModelListener(ModelListener listener) { modelListeners.remove(listener); }

    public void fireModelUpdate() {
        if (!disposed) modelListeners.forEach(ModelListener::onModelChanged);
    }

    @Override public void dispose() {
        if (disposed) return;
        disposed = true;
        positionListeners.clear();
        modelListeners.clear();
        Disposer.dispose(subscriptions);
    }

    protected PsiFile getPsiFile() {
        if (disposed) return null;
        var current = fileFor(editor);
        return current != null ? current : initialFile != null && initialFile.isValid() ? initialFile : null;
    }
    protected Editor getEditor() { return editor; }
    public boolean isValid() { return !disposed && (editor == null || !editor.isDisposed()) && getPsiFile() != null; }

    @Override public Object getCurrentEditorElement() {
        if (disposed || editor == null || editor.isDisposed()) return null;
        var file = getPsiFile();
        if (file == null) return null;
        int offset = editor.getCaretModel().getOffset();
        var element = file.findElementAt(offset);
        if (element == null && offset > 0) element = file.findElementAt(offset - 1);
        return findAcceptableElement(element == null ? file : element);
    }

    protected Object findAcceptableElement(PsiElement element) {
        for (var candidate = element; candidate != null && candidate.isValid(); candidate = candidate.getParent()) {
            if (isSuitable(candidate)) return candidate;
            if (candidate instanceof PsiFile) break;
        }
        return null;
    }

    protected boolean isSuitable(PsiElement element) {
        for (var type : getSuitableClasses()) if (type.isInstance(element)) return true;
        return false;
    }

    protected Class<?>[] getSuitableClasses() { return new Class<?>[0]; }
    @Override public boolean shouldEnterElement(Object element) { return false; }
    @Override public Grouper[] getGroupers() { return Grouper.EMPTY_ARRAY; }
    @Override public Sorter[] getSorters() { return Sorter.EMPTY_ARRAY; }
    @Override public Filter[] getFilters() { return Filter.EMPTY_ARRAY; }
    @Override public Collection<NodeProvider<?>> getNodeProviders() { return List.of(); }
    @Override public boolean isEnabled(NodeProvider<?> provider) { return getNodeProviders().contains(provider); }
}
