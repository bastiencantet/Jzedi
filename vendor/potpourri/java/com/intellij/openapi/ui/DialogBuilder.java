package com.intellij.openapi.ui;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.DimensionService;
import com.intellij.openapi.util.Disposer;
import java.util.Objects;
import javax.swing.JComponent;

public class DialogBuilder implements Disposable {
    private final Project project;
    private final Disposable children = Disposer.newDisposable("DialogBuilder children");
    private String title = "Plugin";
    private String dimensionKey;
    private JComponent center;
    private boolean disposed;

    public DialogBuilder() { this((Project)null); }
    public DialogBuilder(Project project) { this.project = project; }
    public DialogBuilder(java.awt.Component parent) { this(); }

    public void setTitle(String value) { title = Objects.requireNonNull(value); }
    public DialogBuilder title(String value) { setTitle(value); return this; }
    public void setCenterPanel(JComponent value) { center = Objects.requireNonNull(value); }
    public DialogBuilder centerPanel(JComponent value) { setCenterPanel(value); return this; }
    public java.awt.Component getCenterPanel() { return center; }
    public void setDimensionServiceKey(String value) { dimensionKey = value; }
    public DialogBuilder dimensionKey(String value) { setDimensionServiceKey(value); return this; }
    public void addDisposable(Disposable child) { Disposer.register(children, child); }

    private DialogWrapper prepare() {
        if (disposed || center == null) throw new IllegalStateException("Dialog has no available content");
        if (dimensionKey != null) {
            var size = DimensionService.getInstance().getSize(dimensionKey, project);
            if (size != null) center.setPreferredSize(size);
        }
        var dialog = new DialogWrapper(project) {
            @Override protected JComponent createCenterPanel() { return center; }
        };
        dialog.setTitle(title);
        dialog.init();
        return dialog;
    }

    public boolean showAndGet() {
        try { return prepare().showAndGet(); }
        finally { Disposer.dispose(this); }
    }

    public int show() { return showAndGet() ? 0 : 1; }

    public void showNotModal() {
        try { prepare().show(); }
        finally { Disposer.dispose(this); }
    }

    @Override public void dispose() {
        if (disposed) return;
        disposed = true;
        Disposer.dispose(children);
    }
}
