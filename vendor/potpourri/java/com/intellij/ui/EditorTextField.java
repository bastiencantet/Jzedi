package com.intellij.ui;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.impl.EditorImpl;
import com.intellij.openapi.editor.impl.PreviewDocument;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import java.awt.BorderLayout;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import potpourri.WindowPool;

/** A disposable embedded editor backed by a detached preview document. */
public class EditorTextField extends JPanel implements Disposable {
    private final WeakReference<ClassLoader> owner = new WeakReference<>(WindowPool.pluginCallerLoader());
    private Project project;
    private final FileType fileType;
    private final boolean viewer;
    private final boolean oneLine;
    private PreviewDocument document;
    private EditorEx editor;
    private List<EditorCustomization> customizations = List.of();
    private boolean disposed;

    public EditorTextField(Document document, Project project, FileType fileType) {
        this(document, project, fileType, false, true);
    }

    public EditorTextField(Document document, Project project, FileType fileType, boolean viewer, boolean oneLine) {
        super(new BorderLayout());
        checkOwner(project);
        if (!(document instanceof PreviewDocument preview))
            throw new IllegalArgumentException("Expected a detached preview document");
        this.document = preview;
        this.project = project;
        this.fileType = fileType == null ? PlainTextFileType.INSTANCE : fileType;
        this.viewer = viewer;
        this.oneLine = oneLine;
        setOpaque(false);
    }

    static void checkOwner(Project project) {
        if (!SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("Embedded editors require the Swing dispatch thread");
        if (WindowPool.isWindowDisposed(WindowPool.pluginCallerLoader()) || (project != null && project.isDisposed()))
            throw new ProcessCanceledException();
        var current = WindowPool.currentWindowProject();
        if (current != null && current != project)
            throw new IllegalArgumentException("Embedded editor project differs from the active window");
    }

    private void checkLoader() {
        if (owner.get() != WindowPool.pluginCallerLoader())
            throw new IllegalStateException("Embedded editor belongs to another window");
    }

    private void checkLive() {
        checkLoader();
        if (disposed) throw new IllegalStateException("Embedded editor is disposed");
        checkOwner(project);
    }

    void setCustomizations(Iterable<? extends EditorCustomization> features) {
        var copy = new ArrayList<EditorCustomization>();
        for (var feature : features) copy.add(Objects.requireNonNull(feature));
        customizations = List.copyOf(copy);
    }

    public void setDisposedWith(Disposable parent) {
        checkLive();
        if (parent instanceof Project other && other != project)
            throw new IllegalArgumentException("Embedded editor belongs to a different project");
        Disposer.register(parent, this);
    }

    public Document getDocument() { checkLive(); return document; }
    public FileType getFileType() { return fileType; }
    public Project getProject() { return project; }
    public String getText() { return getDocument().getText(); }

    public void setText(String value) {
        var target = getDocument();
        String text = value == null ? "" : value;
        if (oneLine) text = text.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');
        target.setText(text);
    }

    public Editor getEditor() { return getEditor(false); }

    public EditorEx getEditor(boolean create) {
        checkLoader();
        if (disposed || !create) return editor;
        checkLive();
        if (editor != null) return editor;
        var factory = EditorFactory.getInstance();
        var next = (EditorImpl) (viewer ? factory.createViewer(document, project) : factory.createEditor(document, project));
        editor = next;
        try {
            var scroll = next.getScrollPane();
            scroll.setVerticalScrollBarPolicy(oneLine ? JScrollPane.VERTICAL_SCROLLBAR_NEVER
                    : JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
            scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
            next.getSettings().setAdditionalColumnsCount(3);
            if (oneLine) next.getContentComponent().setRows(1);
            for (var feature : customizations) feature.customize(next);
            checkLive();
            add(next.getComponent(), BorderLayout.CENTER);
            customizations = List.of();
            revalidate();
            return next;
        } catch (RuntimeException | LinkageError failure) {
            editor = null;
            factory.releaseEditor(next);
            throw failure;
        }
    }

    public JComponent getComponent() {
        getEditor(true);
        return this;
    }

    @Override public void dispose() {
        if (disposed) return;
        checkLoader();
        disposed = true;
        var previous = editor;
        editor = null;
        document = null;
        project = null;
        customizations = List.of();
        removeAll();
        if (previous != null) EditorFactory.getInstance().releaseEditor(previous);
    }
}
