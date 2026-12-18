package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.lang.LanguageParserDefinitions;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.LanguageFileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.testFramework.LightVirtualFile;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

public abstract class PsiFileFactory {
    public static final com.intellij.openapi.util.Key<PsiFile> ORIGINAL_FILE =
            com.intellij.openapi.util.Key.create("ORIGINAL_FILE");
    private static final int MAX_TEXT_LENGTH = 1_048_576;

    public static PsiFileFactory getInstance(Project project) {
        requireLive(project);
        return project.getService(DetachedFactory.class);
    }

    public abstract PsiFile createFileFromText(String name, FileType type, CharSequence source);

    public static PsiFile createReadOnlyFragment(Project project, String name, LanguageFileType type,
            Document document, BooleanSupplier valid) {
        return ((DetachedFactory) getInstance(project)).createDetached(name, type, document.getText(), document, valid);
    }

    private static void requireLive(Project project) {
        if (Objects.requireNonNull(project).isDisposed()) {
            throw new IllegalStateException("Cannot create PSI for a disposed project");
        }
    }

    private static final class DetachedFactory extends PsiFileFactory {
        private final Project project;

        private DetachedFactory(Project project) {
            this.project = project;
        }

        @Override public PsiFile createFileFromText(String name, FileType type, CharSequence source) {
            requireLive(project);
            Objects.requireNonNull(name);
            Objects.requireNonNull(type);
            Objects.requireNonNull(source);
            if (!(type instanceof LanguageFileType languageType) || type.isBinary()) {
                throw new UnsupportedOperationException("Detached PSI requires a text language file type");
            }
            if (source.length() > MAX_TEXT_LENGTH) throw tooLong();
            String text = source.toString();
            if (text.length() > MAX_TEXT_LENGTH) throw tooLong();

            return createDetached(name, languageType, text, null, () -> true);
        }

        private PsiFile createDetached(String name, LanguageFileType type, String text, Document document, BooleanSupplier valid) {
            requireLive(project);
            if (text.length() > MAX_TEXT_LENGTH) throw tooLong();
            Language language = type.getLanguage();
            var file = document == null ? new LightVirtualFile(name, type, text)
                    : new LightVirtualFile(name, type, text, document.getModificationStamp()) {
                        @Override public boolean isValid() { return valid.getAsBoolean(); }
                    };
            var view = new DetachedView(PsiManager.getInstance(project), file, language);
            view.document = document;
            PsiFile psi;
            if (potpourri.XmlSnapshot.supports(language)) psi = potpourri.XmlSnapshot.fromView(view);
            else {
                var definition = LanguageParserDefinitions.INSTANCE.forLanguage(language);
                if (definition == null) throw new UnsupportedOperationException("No declared parser for " + language.getID());
                psi = definition.createFile(view);
            }
            requireLive(project);
            if (psi == null || psi.getViewProvider() != view || psi.getProject() != project
                    || psi.getVirtualFile() != view.file || psi.getLanguage() != language
                    || psi.isPhysical() || !psi.isValid()) {
                throw new IllegalStateException("Parser did not create PSI for the detached view of " + language.getID());
            }
            view.psi = psi;
            return psi;
        }

        private static IllegalArgumentException tooLong() {
            return new IllegalArgumentException("Detached PSI text exceeds " + MAX_TEXT_LENGTH + " characters");
        }
    }

    /** The view and its read-only document live with this PSI file, outside the editor registry. */
    private static final class DetachedView implements FileViewProvider {
        private final PsiManager manager;
        private final LightVirtualFile file;
        private final Language language;
        private final long stamp;
        private final String contents;
        private volatile PsiFile psi;
        private Document document;

        private DetachedView(PsiManager manager, LightVirtualFile file, Language language) {
            this.manager = manager;
            this.file = file;
            this.language = language;
            file.setWritable(false);
            stamp = file.getModificationStamp();
            contents = file.getContent().toString();
        }

        @Override public PsiManager getManager() { return manager; }
        @Override public LightVirtualFile getVirtualFile() { return file; }
        @Override public Language getBaseLanguage() { return language; }
        @Override public FileType getFileType() { return file.getFileType(); }
        @Override public boolean isPhysical() { return false; }
        @Override public CharSequence getContents() { return contents; }

        @Override public long getModificationStamp() {
            if (!current()) throw new IllegalStateException("The detached PSI view is no longer valid");
            return stamp;
        }

        @Override public PsiFile getPsi(Language candidate) {
            return candidate == language && current() ? psi : null;
        }

        @Override public List<PsiFile> getAllFiles() {
            var current = getPsi(language);
            return current == null ? List.of() : List.of(current);
        }

        @Override public synchronized Document getDocument() {
            if (!current()) return null;
            if (document == null) document = new DetachedDocument(contents, stamp);
            return document;
        }

        private boolean current() {
            return !manager.getProject().isDisposed() && file.isValid() && file.getModificationStamp() == stamp;
        }
    }

    private static final class DetachedDocument extends UserDataHolderBase implements Document {
        private static final Pattern LINE_BREAK = Pattern.compile("\\r\\n|\\r|\\n");

        private final String text;
        private final long stamp;
        private final int[] breakEnds;

        private DetachedDocument(String text, long stamp) {
            this.text = text;
            this.stamp = stamp;
            breakEnds = LINE_BREAK.matcher(text).results().mapToInt(MatchResult::end).toArray();
        }

        @Override public String getText() { return text; }
        @Override public long getModificationStamp() { return stamp; }
        @Override public int getLineCount() { return breakEnds.length + 1; }

        @Override public int getLineNumber(int offset) {
            Objects.checkIndex(offset, text.length() + 1);
            int index = Arrays.binarySearch(breakEnds, offset);
            return index < 0 ? -index - 1 : index + 1;
        }

        @Override public int getLineStartOffset(int line) {
            Objects.checkIndex(line, getLineCount());
            return line == 0 ? 0 : breakEnds[line - 1];
        }

        @Override public int getLineEndOffset(int line) {
            int separator = getLineSeparatorLength(line);
            return separator == 0 ? text.length() : breakEnds[line] - separator;
        }

        @Override public int getLineSeparatorLength(int line) {
            Objects.checkIndex(line, getLineCount());
            if (line == breakEnds.length) return 0;
            int end = breakEnds[line];
            return end >= 2 && text.charAt(end - 2) == '\r' && text.charAt(end - 1) == '\n' ? 2 : 1;
        }
    }
}
