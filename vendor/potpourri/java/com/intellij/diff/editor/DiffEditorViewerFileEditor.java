package com.intellij.diff.editor;

import com.intellij.diff.impl.DiffEditorViewer;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditorState;
import com.intellij.openapi.fileEditor.FileEditorStateLevel;
import com.intellij.openapi.fileEditor.FileEditorWithTextEditors;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.CheckedDisposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JComponent;

public class DiffEditorViewerFileEditor extends UserDataHolderBase
        implements FileEditorWithTextEditors, CheckedDisposable {
    private final Project project;
    private final VirtualFile file;
    private final DiffEditorViewer viewer;
    private final CheckedDisposable content;
    private final PropertyChangeSupport properties = new PropertyChangeSupport(this);
    private final AtomicBoolean invalidated = new AtomicBoolean();
    private volatile boolean disposed;

    public DiffEditorViewerFileEditor(Project project, VirtualFile file, DiffEditorViewer viewer) {
        this.project = project;
        this.file = Objects.requireNonNull(file);
        this.viewer = Objects.requireNonNull(viewer);
        content = Objects.requireNonNull(viewer.getDisposable());
        if (!Disposer.tryRegister(content, this::notifyInvalid)) notifyInvalid();
    }

    public DiffEditorViewerFileEditor(VirtualFile file, DiffEditorViewer viewer) {
        this(viewer.getContext().getProject(), file, viewer);
    }

    public final Project getProject() { return project; }
    public final DiffEditorViewer getEditorViewer() { return viewer; }
    @Override public VirtualFile getFile() { return file; }
    @Override public JComponent getComponent() { return viewer.getComponent(); }
    @Override public JComponent getPreferredFocusedComponent() { return viewer.getPreferredFocusedComponent(); }
    @Override public String getName() { return "Diff"; }
    @Override public boolean isModified() { return false; }
    @Override public boolean isDisposed() { return disposed; }
    @Override public boolean isValid() { return !disposed && !invalidated.get() && !content.isDisposed(); }
    @Override public FileEditorState getState(FileEditorStateLevel level) { return viewer.getState(level); }
    @Override public void setState(FileEditorState state) { viewer.setState(state); }
    @Override public void selectNotify() { if (isValid()) viewer.fireProcessorActivated(); }
    public List<VirtualFile> getFilesToRefresh() { return viewer.getFilesToRefresh(); }
    @Override public List<Editor> getEmbeddedEditors() { return viewer.getEmbeddedEditors(); }

    @Override public void addPropertyChangeListener(PropertyChangeListener listener) {
        properties.addPropertyChangeListener(listener);
    }
    @Override public void removePropertyChangeListener(PropertyChangeListener listener) {
        properties.removePropertyChangeListener(listener);
    }

    @Override public void dispose() {
        disposed = true;
        if (!content.isDisposed()) Disposer.dispose(content);
        notifyInvalid();
    }

    private void notifyInvalid() {
        if (invalidated.compareAndSet(false, true)) properties.firePropertyChange(PROP_VALID, true, false);
    }
}
