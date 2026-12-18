package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.lang.LanguageParserDefinitions;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.impl.FileDocumentManagerImpl;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.LanguageFileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.LightVirtualFile;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/** Parser-backed views of open in-memory editor tabs, independent of the active editor snapshot. */
final class LightPsiFiles {
    private final IdentityHashMap<Document, Entry> documents = new IdentityHashMap<>();

    private static LightPsiFiles existing(Project project) {
        return project == null || project.isDisposed() ? null
                : ApplicationManager.projectServiceIfCreated(LightPsiFiles.class, project);
    }

    static void attach(Project project, Document document, VirtualFile file) {
        if (!(file instanceof LightVirtualFile) || !(file.getFileType() instanceof LanguageFileType type)
                || !potpourri.XmlSnapshot.supports(type.getLanguage())
                && LanguageParserDefinitions.INSTANCE.declaredClassName(type.getLanguage()) == null) return;
        var registry = project.getService(LightPsiFiles.class);
        var entry = new Entry(project, document, file, type);
        synchronized (registry) {
            if (!entry.open()) throw new IllegalStateException("File and document are no longer associated");
            if (registry.documents.putIfAbsent(document, entry) != null)
                throw new IllegalStateException("Document already has a language view in this project");
        }
    }

    static void detach(Project project, Document document) {
        var registry = existing(project);
        if (registry == null) return;
        synchronized (registry) {
            var entry = registry.documents.remove(document);
            if (entry != null) entry.closed = true;
        }
    }

    private static Entry entry(Project project, Document document) {
        if (document == null) return null;
        var registry = existing(project);
        if (registry == null) return null;
        synchronized (registry) {
            var entry = registry.documents.get(document);
            return entry != null && entry.open() ? entry : null;
        }
    }

    static boolean ownsOpenFile(Project project, VirtualFile file) {
        var active = entry(project, FileDocumentManagerImpl.registeredDocument(file));
        return active != null && active.file == file;
    }

    static Document committedDocument(Project project, PsiFile file) {
        var active = entry(project, FileDocumentManagerImpl.registeredDocument(file.getVirtualFile()));
        var view = active == null ? null : active.current;
        return view != null && view.psi == file ? view.committedDocument() : null;
    }

    static String committedText(Project project, Document document) {
        var active = entry(project, document);
        var view = active == null ? null : active.current;
        return active == null ? null : view == null ? active.initialText : view.contents;
    }

    static Long committedStamp(Project project, Document document) {
        var active = entry(project, document);
        var view = active == null ? null : active.current;
        return active == null ? null : view == null ? active.initialStamp : view.stamp;
    }

    static PsiFile file(Project project, Document document, boolean create) {
        var entry = entry(project, document);
        if (entry == null) return null;
        return entry.read(create);
    }

    static Document document(Project project, PsiFile file) {
        if (file == null) return null;
        var document = FileDocumentManagerImpl.registeredDocument(file.getVirtualFile());
        var entry = entry(project, document);
        return entry != null && entry.read(false) == file ? document : null;
    }

    static boolean commit(Project project, Document document) {
        var entry = entry(project, document);
        if (entry == null) return false;
        PsiFile changed = entry.refresh();
        if (changed != null) {
            var manager = PsiManager.getInstance(project);
            manager.markModified();
            manager.childrenChanged(changed);
        }
        return true;
    }

    static Document[] uncommitted(Project project, Document active) {
        var registry = existing(project);
        if (registry == null) return active == null ? new Document[0] : new Document[]{active};
        var result = new ArrayList<Document>();
        if (active != null) result.add(active);
        synchronized (registry) {
            for (var entry : registry.documents.values()) {
                if (entry.document != active && entry.open() && entry.dirty()) result.add(entry.document);
            }
        }
        return result.toArray(Document[]::new);
    }

    private static final class Entry {
        private final Project project;
        private final Document document;
        private final VirtualFile file;
        private final LanguageFileType type;
        private final long initialStamp;
        private final String initialText;
        private volatile boolean closed;
        private volatile View current;
        private boolean creating;

        Entry(Project project, Document document, VirtualFile file, LanguageFileType type) {
            this.project = project;
            this.document = document;
            this.file = file;
            this.type = type;
            initialStamp = document.getModificationStamp();
            initialText = document.getText();
            if (initialStamp != document.getModificationStamp()) throw new IllegalStateException("The tab changed while opening PSI");
        }

        boolean open() {
            return !closed && !project.isDisposed() && file.isValid() && file.getFileType() == type
                    && FileDocumentManagerImpl.registeredDocument(file) == document
                    && FileDocumentManagerImpl.registeredFile(document) == file;
        }

        boolean dirty() {
            var previous = current;
            return (previous == null ? initialStamp : previous.stamp) != document.getModificationStamp();
        }

        synchronized PsiFile read(boolean create) {
            if (!open() || dirty()) return null;
            if (current == null && create) build();
            return current == null ? null : current.psi;
        }

        synchronized PsiFile refresh() {
            if (!open()) throw new IllegalStateException("The tab was closed");
            if (!dirty()) return null;
            return build();
        }

        private PsiFile build() {
            if (creating) throw new IllegalStateException("Recursive creation of the same PSI file");
            creating = true;
            try {
                var view = new View(this);
                PsiFile psi;
                if (potpourri.XmlSnapshot.supports(type.getLanguage())) psi = potpourri.XmlSnapshot.fromView(view);
                else {
                    var definition = Objects.requireNonNull(
                            LanguageParserDefinitions.INSTANCE.forLanguage(type.getLanguage()), "Missing parser definition");
                    psi = Objects.requireNonNull(definition.createFile(view), "The parser returned no PSI file");
                }
                if (!open() || view.stamp != document.getModificationStamp() || !psi.isValid()
                        || psi.getViewProvider() != view || psi.getProject() != project || psi.getVirtualFile() != file)
                    throw new IllegalStateException("The parser did not return PSI for this tab revision");
                view.psi = psi;
                current = view;
                return psi;
            } finally {
                creating = false;
            }
        }
    }

    private static final class View implements FileViewProvider {
        private final Entry owner;
        private final long stamp;
        private final String contents;
        private volatile PsiFile psi;
        private Document frozenDocument;

        View(Entry owner) {
            this.owner = owner;
            stamp = owner.document.getModificationStamp();
            if (owner.document.getTextLength() > 1_048_576)
                throw new IllegalArgumentException("The document exceeds the in-memory PSI limit");
            contents = owner.document.getText();
            if (stamp != owner.document.getModificationStamp())
                throw new IllegalStateException("The tab changed while reading its contents");
        }

        synchronized Document committedDocument() {
            if (owner.open() && stamp == owner.document.getModificationStamp()) return owner.document;
            if (frozenDocument == null) frozenDocument = PsiDocumentManager.frozenDocument(contents, stamp);
            return frozenDocument;
        }

        @Override public Language getBaseLanguage() { return owner.type.getLanguage(); }
        @Override public PsiManager getManager() { return PsiManager.getInstance(owner.project); }
        @Override public Document getDocument() { return owner.open() ? owner.document : null; }
        @Override public CharSequence getContents() { return contents; }
        @Override public VirtualFile getVirtualFile() { return owner.file; }
        @Override public FileType getFileType() { return owner.type; }
        @Override public boolean isPhysical() { return false; }
        @Override public long getModificationStamp() {
            if (!owner.open() || (psi != null && owner.current != this))
                throw new IllegalStateException("The tab revision has expired");
            return owner.document.getModificationStamp();
        }
        @Override public PsiFile getPsi(Language language) {
            return language == getBaseLanguage() && owner.current == this && owner.open() && !owner.dirty()
                    ? psi : null;
        }
        @Override public List<PsiFile> getAllFiles() {
            var file = getPsi(getBaseLanguage());
            return file == null ? List.of() : List.of(file);
        }
    }
}
