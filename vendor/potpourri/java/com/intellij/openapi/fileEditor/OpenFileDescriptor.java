package com.intellij.openapi.fileEditor;

import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.Objects;

/** A target within the owning project. Only a registered editor can handle a navigation request. */
public class OpenFileDescriptor implements FileEditorNavigatable, Comparable<OpenFileDescriptor> {
    public static final DataKey<Editor> NAVIGATE_IN_EDITOR = DataKey.create("NAVIGATE_IN_EDITOR");
    private final Project project;
    private final VirtualFile file;
    private final int line, column, offset;
    private boolean currentWindow;
    private boolean preview;
    private boolean disposed;
    private ScrollType scroll = ScrollType.CENTER;

    public OpenFileDescriptor(Project project, VirtualFile file) { this(project, file, -1); }
    public OpenFileDescriptor(Project project, VirtualFile file, int offset) {
        this(project, file, -1, -1, offset);
    }
    public OpenFileDescriptor(Project project, VirtualFile file, int line, int column) {
        this(project, file, line, column, false);
    }
    public OpenFileDescriptor(Project project, VirtualFile file, int line, int column, boolean persistent) {
        this(project, file, line, column, -1);
    }
    private OpenFileDescriptor(Project project, VirtualFile file, int line, int column, int offset) {
        this.project = Objects.requireNonNull(project);
        this.file = Objects.requireNonNull(file);
        this.line = line;
        this.column = column;
        this.offset = offset;
    }

    public Project getProject() { return project; }
    @Override public VirtualFile getFile() { return file; }
    public int getLine() { return line; }
    public int getColumn() { return column; }
    public int getOffset() {
        var doc = FileDocumentManager.getInstance().getCachedDocument(file);
        return offset >= 0 || doc == null || line < 0 ? offset : target(doc);
    }

    private int target(com.intellij.openapi.editor.Document doc) {
        if (offset >= 0) return Math.min(offset, doc.getTextLength());
        if (line < 0) return -1;
        if (line >= doc.getLineCount()) return doc.getTextLength();
        int start = doc.getLineStartOffset(line);
        return start + Math.min(Math.max(0, column), doc.getLineEndOffset(line) - start);
    }

    public OpenFileDescriptor setUseCurrentWindow(boolean value) { currentWindow = value; return this; }
    @Override public boolean isUseCurrentWindow() { return currentWindow; }
    public OpenFileDescriptor setUsePreviewTab(boolean value) { preview = value; return this; }
    @Override public boolean isUsePreviewTab() { return preview; }
    public void setScrollType(ScrollType value) { scroll = Objects.requireNonNull(value); }
    @Override public boolean canNavigate() { return !disposed && !project.isDisposed() && file.isValid(); }
    @Override public boolean canNavigateToSource() { return canNavigate() && !file.isDirectory(); }

    @Override public void navigate(boolean requestFocus) { navigateInEditor(project, requestFocus); }

    public boolean navigateInEditor(Project target, boolean focus) {
        if (project != target || !canNavigateToSource()) return false;
        return !FileEditorManager.getInstance(target).openEditor(this, focus).isEmpty();
    }

    public void navigateIn(Editor editor) {
        if (!canNavigateToSource() || editor.isDisposed() || editor.getProject() != project
                || editor.getVirtualFile() != file) return;
        int position = target(editor.getDocument());
        if (position < 0) return;
        editor.getSelectionModel().removeSelection();
        editor.getCaretModel().moveToOffset(position);
        editor.getScrollingModel().scrollToCaret(scroll);
    }

    public static void navigateInEditor(OpenFileDescriptor descriptor, Editor editor) { descriptor.navigateIn(editor); }
    public static TextRange getRangeToUnfoldOnNavigation(Editor editor) {
        var document = editor.getDocument();
        int line = document.getLineNumber(editor.getCaretModel().getOffset());
        return new TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line));
    }

    @Override public int compareTo(OpenFileDescriptor other) {
        int comparison = file.getPath().compareTo(other.file.getPath());
        if (comparison == 0) comparison = Integer.compare(offset, other.offset);
        if (comparison == 0) comparison = Integer.compare(line, other.line);
        if (comparison == 0) comparison = Integer.compare(column, other.column);
        return comparison;
    }

    public void dispose() { disposed = true; }
}
