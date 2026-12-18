package com.intellij.psi.codeStyle;

import com.intellij.application.options.CodeStyle;
import com.intellij.formatting.BlockFormatter;
import com.intellij.formatting.FormattingContext;
import com.intellij.formatting.FormattingMode;
import com.intellij.lang.ASTNode;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.*;
import com.intellij.util.IncorrectOperationException;
import com.intellij.util.ThrowableRunnable;
import java.util.*;

public abstract class CodeStyleManager {
    private static final class Local extends CodeStyleManager {
        final Project project;
        Local(Project project) { this.project = project; }
        @Override public Project getProject() { return project; }
    }
    private final ThreadLocal<Boolean> disabled = new ThreadLocal<>();
    private final ThreadLocal<FormattingMode> mode = new ThreadLocal<>();
    public abstract Project getProject();
    public static CodeStyleManager getInstance(Project project) { return project.getService(Local.class); }
    public static CodeStyleManager getInstance(PsiManager manager) { return getInstance(manager.getProject()); }
    private PsiDocumentManager manager() { return PsiDocumentManager.getInstance(getProject()); }
    private Document document(PsiFile file) {
        if (file == null || !file.isValid() || file.getProject() != getProject() || getProject().isDisposed())
            throw new IllegalArgumentException("Expected a current project PSI file");
        var doc = manager().getDocument(file);
        if (doc == null) throw new IllegalArgumentException("Missing document");
        return doc;
    }
    public static FormattingMode getCurrentFormattingMode(Project project) {
        return Objects.requireNonNullElse(getInstance(project).mode.get(), FormattingMode.REFORMAT);
    }
    private PsiElement apply(PsiElement element, TextRange range, FormattingMode requested) {
        if (!element.isValid()) throw new IncorrectOperationException("Stale formatting element");
        var file = element.getContainingFile();
        var doc = document(file);
        Objects.checkFromToIndex(range.getStartOffset(), range.getEndOffset(), doc.getTextLength());
        if (Boolean.TRUE.equals(disabled.get())) return element;
        var old = mode.get();
        mode.set(requested);
        int start = element.getTextRange().getStartOffset();
        try {
            BlockFormatter.format(FormattingContext.create(element, range, CodeStyle.getSettings(file), requested), doc);
        } finally {
            if (old == null) mode.remove(); else mode.set(old);
        }
        if (element.isValid()) return element;
        var next = manager().getPsiFile(doc);
        if (next == null) throw new IncorrectOperationException("No PSI after formatting");
        if (element == file) return next;
        for (var item = next.findElementAt(start); item != null; item = item.getParent())
            if (element.getClass().isInstance(item)) return item;
        throw new IncorrectOperationException("Formatted element is no longer present");
    }
    public PsiElement reformat(PsiElement element) { return reformat(element, false); }
    public PsiElement reformat(PsiElement element, boolean whitespaceOnly) {
        return apply(element, element.getTextRange(), FormattingMode.REFORMAT);
    }
    public PsiElement reformatRange(PsiElement element, int start, int end) { return reformatRange(element, start, end, false); }
    public PsiElement reformatRange(PsiElement element, int start, int end, boolean whitespaceOnly) {
        return apply(element, new TextRange(start, end), FormattingMode.REFORMAT);
    }
    public void reformatText(PsiFile file, int start, int end) { reformatRange(file, start, end); }
    public void reformatText(PsiFile file, Collection<? extends TextRange> ranges, boolean whitespaceOnly) { reformatText(file, ranges); }
    public void reformatText(PsiFile file, Collection<? extends TextRange> ranges) {
        var sorted = new ArrayList<TextRange>(ranges);
        sorted.sort(Comparator.comparingInt(TextRange::getStartOffset));
        var merged = new ArrayList<TextRange>();
        int length = document(file).getTextLength();
        for (var range : sorted) {
            Objects.checkFromToIndex(range.getStartOffset(), range.getEndOffset(), length);
            if (!merged.isEmpty() && merged.get(merged.size() - 1).getEndOffset() >= range.getStartOffset()) {
                var old = merged.remove(merged.size() - 1);
                range = new TextRange(old.getStartOffset(), Math.max(old.getEndOffset(), range.getEndOffset()));
            }
            merged.add(range);
        }
        for (int i = merged.size() - 1; i >= 0; i--) file = (PsiFile) apply(file, merged.get(i), FormattingMode.REFORMAT);
    }
    public void reformatTextWithContext(PsiFile file, Collection<? extends TextRange> ranges) { reformatText(file, ranges); }
    public void reformatTextWithContext(PsiFile file, ChangedRangesInfo info) { reformatText(file, info.allChangedRanges); }
    public void reformatChanges(PsiFile file, ChangedRangesInfo info) { reformatTextWithContext(file, info); }
    public void reformatNewlyAddedElement(ASTNode parent, ASTNode child) { reformat(child.getPsi()); }
    public void adjustLineIndent(PsiFile file, TextRange range) { apply(file, range, FormattingMode.ADJUST_INDENT); }
    public int adjustLineIndent(PsiFile file, int offset) {
        var doc = document(file);
        int line = doc.getLineNumber(offset);
        int start = doc.getLineStartOffset(line);
        int before = getLineIndent(doc, offset).length();
        adjustLineIndent(file, new TextRange(Math.max(0, start - 1), doc.getLineEndOffset(line)));
        int after = getLineIndent(doc, start).length();
        return Math.max(start + after, offset + after - before);
    }
    public int adjustLineIndent(Document doc, int offset) { return adjustLineIndent(manager().getPsiFile(doc), offset); }
    public void scheduleIndentAdjustment(Document doc, int offset) {
        manager().performForCommittedDocument(doc, () -> adjustLineIndent(doc, offset));
    }
    public boolean isLineToBeIndented(PsiFile file, int offset) {
        var doc = document(file);
        return offset <= doc.getLineStartOffset(doc.getLineNumber(offset)) + getLineIndent(doc, offset).length();
    }
    public String getLineIndent(PsiFile file, int offset) { return getLineIndent(document(file), offset); }
    public String getLineIndent(PsiFile file, int offset, FormattingMode mode) { return getLineIndent(file, offset); }
    public String getLineIndent(Document doc, int offset) {
        int line = doc.getLineNumber(offset), start = doc.getLineStartOffset(line), end = start;
        var chars = doc.getCharsSequence();
        int limit = doc.getLineEndOffset(line);
        while (end < limit && (chars.charAt(end) == ' ' || chars.charAt(end) == '\t')) end++;
        return chars.subSequence(start, end).toString();
    }
    public List<String> getLineIndents(PsiFile file) {
        var doc = document(file);
        var lines = new ArrayList<String>();
        for (int i = 0; i < doc.getLineCount(); i++) lines.add(getLineIndent(doc, doc.getLineStartOffset(i)));
        return lines;
    }
    private record Width(int columns) implements Indent {
        private int value(Indent other) { return ((Width) other).columns; }
        public boolean isGreaterThan(Indent other) { return columns > value(other); }
        public Indent min(Indent other) { return isGreaterThan(other) ? other : this; }
        public Indent max(Indent other) { return isGreaterThan(other) ? this : other; }
        public Indent add(Indent other) { return new Width(Math.addExact(columns, value(other))); }
        public Indent subtract(Indent other) { return new Width(Math.max(0, columns - value(other))); }
        public boolean isZero() { return columns == 0; }
    }
    public Indent zeroIndent() { return new Width(0); }
    public Indent getIndent(String text, FileType type) {
        int tab = Math.max(1, CodeStyle.getSettings(getProject()).getTabSize(type));
        int width = 0;
        for (char c : text.toCharArray()) width += c == '\t' ? tab - width % tab : 1;
        return new Width(width);
    }
    public String fillIndent(Indent indent, FileType type) {
        var settings = CodeStyle.getSettings(getProject());
        int width = ((Width) indent).columns;
        int tab = Math.max(1, settings.getTabSize(type));
        return settings.useTabCharacter(type) ? "\t".repeat(width / tab) + " ".repeat(width % tab) : " ".repeat(width);
    }
    public boolean isSequentialProcessingAllowed() { return mode.get() == null; }
    public <E extends Throwable> void performActionWithFormatterDisabled(ThrowableRunnable<E> operation) throws E {
        var previous = disabled.get();
        disabled.set(true);
        try { operation.run(); }
        finally { if (previous == null) disabled.remove(); else disabled.set(previous); }
    }
    public void performActionWithFormatterDisabled(Runnable operation) {
        performActionWithFormatterDisabled((ThrowableRunnable<RuntimeException>) operation::run);
    }
    public <T> T performActionWithFormatterDisabled(Computable<T> operation) {
        var previous = disabled.get();
        disabled.set(true);
        try { return operation.compute(); }
        finally { if (previous == null) disabled.remove(); else disabled.set(previous); }
    }
}
