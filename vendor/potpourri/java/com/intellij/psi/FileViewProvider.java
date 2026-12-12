package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.List;
import java.util.Set;

public interface FileViewProvider {
    PsiFile getPsi(Language language);
    default PsiManager getManager() { throw unsupported(); }
    default Document getDocument() { throw unsupported(); }
    default CharSequence getContents() { throw unsupported(); }
    default VirtualFile getVirtualFile() { throw unsupported(); }
    default Language getBaseLanguage() { throw unsupported(); }
    default Set<Language> getLanguages() { return Set.of(getBaseLanguage()); }
    default boolean hasLanguage(Language language) { return getLanguages().contains(language); }
    default List<PsiFile> getAllFiles() { throw unsupported(); }
    default FileType getFileType() { throw unsupported(); }
    default long getModificationStamp() { throw unsupported(); }
    default boolean isPhysical() { throw unsupported(); }
    default boolean supportsIncrementalReparse(Language language) { return false; }

    private static UnsupportedOperationException unsupported() {
        return new UnsupportedOperationException("The view does not expose a committed file snapshot");
    }
}

final class SnapshotFileViewProvider implements FileViewProvider {
    private final PsiFile file;
    private final PsiDocumentManager attachment;

    SnapshotFileViewProvider(PsiFile file) {
        this.file = file;
        attachment = PsiDocumentManager.snapshotOwner(file);
    }

    private PsiDocumentManager owner() {
        return attachment == null ? PsiDocumentManager.snapshotOwner(file) : attachment;
    }

    @Override public PsiManager getManager() { return file.getManager(); }
    @Override public Document getDocument() {
        var owner = owner();
        if (owner != null) return owner.getDocument(file);
        var project = file.getProject();
        return project == null || project.isDisposed() ? null : potpourri.DiskSnapshot.document(file, project);
    }
    @Override public Language getBaseLanguage() { return file.getLanguage(); }
    @Override public VirtualFile getVirtualFile() { return file.getVirtualFile(); }

    @Override public PsiFile getPsi(Language language) {
        if (language != getBaseLanguage() || !file.isValid()) return null;
        var owner = owner();
        return owner == null || owner.getDocument(file) != null ? file : null;
    }

    @Override public List<PsiFile> getAllFiles() {
        return getPsi(getBaseLanguage()) == null ? List.of() : List.of(file);
    }

    @Override public FileType getFileType() { return file.getFileType(); }
    @Override public boolean isPhysical() { return file.isPhysical(); }

    @Override public CharSequence getContents() {
        requireCurrentFile();
        return file.getText();
    }

    @Override public long getModificationStamp() {
        requireCurrentFile();
        var document = getDocument();
        if (document != null) return document.getModificationStamp();
        return file.getModificationStamp();
    }

    private void requireCurrentFile() {
        if (getPsi(getBaseLanguage()) == null) throw new IllegalStateException("The PSI snapshot is no longer current");
    }
}
