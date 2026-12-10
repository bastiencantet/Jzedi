package com.intellij.openapi.editor;

import com.intellij.openapi.editor.impl.*;
import com.intellij.openapi.project.Project;

/** Detached Swing previews do not replace the active action's PSI or file bindings. */
public abstract class EditorFactory {
    private static final EditorFactory INSTANCE = new EditorFactory() {};
    public static EditorFactory getInstance() { return INSTANCE; }
    public Document createDocument(CharSequence source) { return new PreviewDocument(source); }
    public Editor createEditor(Document document) { return createEditor(document, null); }
    public Editor createViewer(Document document) { return createViewer(document, null); }
    public Editor createEditor(Document document, Project project) { return create(document, project, false); }
    public Editor createViewer(Document document, Project project) { return create(document, project, true); }
    private Editor create(Document document, Project project, boolean viewer) {
        if (!(document instanceof PreviewDocument preview))
            throw new IllegalArgumentException("Expected a detached preview document");
        return new EditorImpl(preview, project, viewer);
    }
    public void releaseEditor(Editor editor) {
        if (!(editor instanceof EditorImpl preview)) throw new IllegalArgumentException("Not a preview editor");
        preview.release();
    }
}
