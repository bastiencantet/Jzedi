package com.intellij.openapi.fileEditor.impl.text;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorPolicy;
import com.intellij.openapi.fileEditor.impl.DefaultPlatformFileEditorProvider;
import com.intellij.openapi.fileEditor.TextEditor;
import com.intellij.openapi.fileEditor.impl.FileDocumentManagerImpl;
import com.intellij.openapi.fileTypes.UnknownFileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileWithoutContent;
import com.intellij.testFramework.LightVirtualFile;
import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import javax.swing.JComponent;

/** Creates detached, read-only views of bounded text files. */
public class TextEditorProvider implements DefaultPlatformFileEditorProvider {
    private static final int MAX_TEXT = 1024 * 1024;
    private static final TextEditorProvider INSTANCE = new TextEditorProvider();
    public static final Companion Companion = new Companion();

    public static final class Companion {
        public TextEditorProvider getInstance() { return INSTANCE; }
    }

    public static TextEditorProvider getInstance() { return INSTANCE; }

    @Override public boolean accept(Project project, VirtualFile file) {
        if (file == null || !file.isValid() || file.isDirectory() || file instanceof VirtualFileWithoutContent) return false;
        var type = file.getFileType();
        return type == UnknownFileType.INSTANCE || !type.isBinary();
    }

    @Override public FileEditor createEditor(Project project, VirtualFile file) {
        if (file != null) {
            try {
                potpourri.ActionFileAccess.checkPreview(file);
            } catch (IOException denied) {
                throw new UncheckedIOException("Text editor preview is outside the chooser roots", denied);
            }
        }
        if (!accept(project, file)) throw new IllegalArgumentException("Expected a text file");
        var cached = FileDocumentManager.getInstance().getCachedDocument(file);
        if (cached != null) {
            if (cached.getTextLength() > MAX_TEXT) throw new IllegalArgumentException("Text editor preview exceeds 1 MiB");
            return createPreview(project, file, cached.getText(), false);
        }
        try (var input = potpourri.ActionFileAccess.openPreview(file)) {
            byte[] data = input.readNBytes(MAX_TEXT + 1);
            if (data.length > MAX_TEXT) throw new IllegalArgumentException("Text editor preview exceeds 1 MiB");
            String text = file.getCharset().newDecoder().decode(ByteBuffer.wrap(data)).toString();
            if (text.indexOf(0) >= 0) throw new IllegalArgumentException("Expected text without NUL characters");
            return createPreview(project, file, text, false);
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot read text editor preview", failure);
        }
    }

    static TextEditor createPreview(Project project, VirtualFile file, CharSequence content, boolean register) {
        return new Preview(project, file, content, register);
    }

    @Override public String getEditorTypeId() { return "text-editor"; }
    @Override public FileEditorPolicy getPolicy() { return FileEditorPolicy.NONE; }

    private static final class Preview extends UserDataHolderBase implements TextEditor {
        private final VirtualFile file;
        private final CharSequence initialText;
        private final boolean registered;
        private final Editor editor;

        Preview(Project project, VirtualFile file, CharSequence content, boolean register) {
            var factory = EditorFactory.getInstance();
            this.file = file;
            editor = factory.createEditor(factory.createDocument(content), project, file, true);
            initialText = editor.getDocument().getText();
            registered = register;
            if (registered) FileDocumentManagerImpl.registerDocument(editor.getDocument(), file);
        }

        @Override public Editor getEditor() { return editor; }
        @Override public VirtualFile getFile() { return file; }
        @Override public JComponent getComponent() { return editor.getComponent(); }
        @Override public JComponent getPreferredFocusedComponent() { return editor.getContentComponent(); }
        @Override public String getName() { return file.getName(); }
        @Override public boolean isModified() {
            CharSequence baseline = registered && file instanceof LightVirtualFile light ? light.getContent() : initialText;
            return !editor.getDocument().getText().contentEquals(baseline);
        }
        @Override public boolean isValid() { return !editor.isDisposed() && file.isValid(); }
        @Override public void addPropertyChangeListener(PropertyChangeListener listener) {}
        @Override public void removePropertyChangeListener(PropertyChangeListener listener) {}

        @Override public void dispose() {
            if (registered && FileDocumentManagerImpl.registeredDocument(file) == editor.getDocument())
                FileDocumentManagerImpl.unregisterDocument(file);
            EditorFactory.getInstance().releaseEditor(editor);
        }
    }
}
