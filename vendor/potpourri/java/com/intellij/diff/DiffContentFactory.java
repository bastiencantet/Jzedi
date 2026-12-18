package com.intellij.diff;

import com.intellij.diff.contents.DiffContent;
import com.intellij.diff.contents.DiffContentBase;
import com.intellij.diff.contents.DocumentContent;
import com.intellij.diff.contents.EmptyContent;
import com.intellij.diff.contents.FileContent;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.LineSeparator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.util.Objects;

/** Creates detached text comparisons and retains live documents when passed by a plugin. */
public abstract class DiffContentFactory {
    private static final DiffContentFactory INSTANCE = new DiffContentFactory() {};

    public static DiffContentFactory getInstance() { return INSTANCE; }
    public EmptyContent createEmpty() { return new EmptyContent(); }

    private static final class Text extends DiffContentBase implements DocumentContent {
        private final Document document;
        private final FileType type;
        private final VirtualFile highlight;
        private final LineSeparator separator;

        Text(Document document, FileType type, VirtualFile highlight, LineSeparator separator) {
            this.document = Objects.requireNonNull(document);
            this.type = type;
            this.highlight = highlight;
            this.separator = separator;
        }

        @Override public Document getDocument() { return document; }
        @Override public FileType getContentType() { return type; }
        @Override public VirtualFile getHighlightFile() { return highlight; }
        @Override public LineSeparator getLineSeparator() { return separator; }
        @Override public Charset getCharset() { return highlight == null ? null : highlight.getCharset(); }
    }

    private static LineSeparator firstSeparator(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') return LineSeparator.LF;
            if (text.charAt(i) == '\r') {
                return i + 1 < text.length() && text.charAt(i + 1) == '\n' ? LineSeparator.CRLF : LineSeparator.CR;
            }
        }
        return null;
    }

    private static DocumentContent createText(String text, FileType type, VirtualFile highlight,
                                              boolean retainSeparator, boolean editable) {
        var normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        Document document = EditorFactory.getInstance().createDocument(normalized);
        document.setReadOnly(!editable);
        return new Text(document, type, highlight, retainSeparator ? firstSeparator(text) : null);
    }

    public DocumentContent create(String text) { return create(text, (FileType) null); }
    public DocumentContent create(String text, FileType type) { return create(text, type, false); }
    public DocumentContent create(String text, FileType type, boolean retainSeparator) {
        return createText(text, type, null, retainSeparator, false);
    }
    public DocumentContent create(String text, VirtualFile file) { return create((Project) null, text, file); }
    public DocumentContent create(String text, DocumentContent context) { return create((Project) null, text, context); }
    public DocumentContent create(Project project, String text) { return create(text); }
    public DocumentContent create(Project project, String text, FileType type) { return create(text, type); }
    public DocumentContent create(Project project, String text, FileType type, boolean retainSeparator) {
        return create(text, type, retainSeparator);
    }
    public DocumentContent create(Project project, String text, VirtualFile file) {
        return createText(text, file == null ? null : file.getFileType(), file, false, false);
    }
    public DocumentContent create(Project project, String text, DocumentContent context) {
        return context == null ? create(text)
                : createText(text, context.getContentType(), context.getHighlightFile(), false, false);
    }
    public DocumentContent createEditable(Project project, String text, FileType type) {
        return createText(text, type, null, false, true);
    }
    public DocumentContent create(Project project, String text, FilePath path) {
        return createText(text, path.getFileType(), path.getVirtualFile(), false, false);
    }

    public DocumentContent create(Document document, DocumentContent context) {
        return create(null, document, context);
    }
    public DocumentContent create(Project project, Document document) {
        return create(project, document, FileDocumentManager.getInstance().getFile(document));
    }
    public DocumentContent create(Project project, Document document, FileType type) {
        return new Text(document, type, null, null);
    }
    public DocumentContent create(Project project, Document document, VirtualFile file) {
        return new Text(document, file == null ? null : file.getFileType(), file, null);
    }
    public DocumentContent create(Project project, Document document, DocumentContent context) {
        return context == null ? create(project, document)
                : new Text(document, context.getContentType(), context.getHighlightFile(), context.getLineSeparator());
    }

    public DiffContent create(Project project, VirtualFile file) {
        Document document = FileDocumentManager.getInstance().getCachedDocument(file);
        return document == null ? createFile(project, file) : create(project, document, file);
    }
    public DiffContent create(Project project, VirtualFile file, VirtualFile highlight) {
        return highlight == null ? create(project, file) : create(project, createDocument(project, file).getDocument(), highlight);
    }
    public DocumentContent createDocument(Project project, VirtualFile file) {
        Document document = FileDocumentManager.getInstance().getCachedDocument(file);
        if (document != null) return create(project, document, file);
        return createText(snapshot(file).getText(), file.getFileType(), file, true, false);
    }
    public FileContent createFile(Project project, VirtualFile file) { return snapshot(file); }

    static FileSnapshot snapshot(VirtualFile file) {
        try {
            return new FileSnapshot(file);
        } catch (IOException error) {
            throw new UncheckedIOException("Cannot read the comparison file", error);
        }
    }

    public DocumentContent createFragment(Project project, Document document, TextRange range) {
        return createFragment(project, create(project, document), range);
    }
    public DocumentContent createFragment(Project project, DocumentContent content, TextRange range) {
        return create(project, content.getDocument().getText(range), content);
    }
}
