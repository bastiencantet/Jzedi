package com.intellij.codeInspection;

import com.intellij.lang.annotation.ProblemGroup;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.Navigatable;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import java.util.Objects;

public class ProblemDescriptorBase extends CommonProblemDescriptorImpl implements ProblemDescriptor {
    private final PsiElement start;
    private final PsiElement end;
    private final TextRange relativeRange;
    private final ProblemHighlightType highlight;
    private final boolean afterEndOfLine;
    private final boolean showTooltip;
    private final boolean onTheFly;
    private final Document document;
    private final Long revision;
    private TextAttributesKey attributes;
    private ProblemGroup group;
    private Navigatable navigatable;

    public ProblemDescriptorBase(PsiElement start, PsiElement end, String description, LocalQuickFix[] fixes,
                                 ProblemHighlightType highlight, boolean afterEndOfLine, TextRange relativeRange,
                                 boolean showTooltip, boolean onTheFly) {
        super(description, fixes);
        this.start = Objects.requireNonNull(start);
        this.end = Objects.requireNonNull(end);
        this.relativeRange = relativeRange;
        this.highlight = Objects.requireNonNull(highlight);
        this.afterEndOfLine = afterEndOfLine;
        this.showTooltip = showTooltip;
        this.onTheFly = onTheFly;
        if (start.getProject() != end.getProject() || anchorFile(start) != anchorFile(end))
            throw new IllegalArgumentException("Problem endpoints belong to different files");
        if (relativeRange != null && (start != end || relativeRange.getEndOffset() > start.getTextLength()))
            throw new IllegalArgumentException("Problem range is outside its PSI element: " + relativeRange);
        var owner = start.getProject();
        var file = anchorFile(start);
        document = file == null || owner == null || owner.isDisposed() ? null
                : PsiDocumentManager.getInstance(owner).getCachedDocument(file);
        revision = documentRevision(document);
    }

    private static Long documentRevision(Document document) {
        if (document == null) return null;
        try { return document.getModificationStamp(); }
        catch (UnsupportedOperationException ignored) { return null; }
    }

    static PsiFile anchorFile(PsiElement element) {
        return element instanceof PsiFile file ? file : element.getContainingFile();
    }

    private boolean valid(PsiElement element) {
        var project = element.getProject();
        return element.isValid() && (project == null || !project.isDisposed())
                && (revision == null || revision.equals(documentRevision(document)));
    }

    public boolean isOnTheFly() { return onTheFly; }
    @Override public PsiElement getStartElement() { return valid(start) ? start : null; }
    @Override public PsiElement getEndElement() { return valid(end) ? end : null; }
    @Override public PsiElement getPsiElement() {
        var first = getStartElement();
        var last = getEndElement();
        return first == last ? first : first == null || last == null ? null : PsiTreeUtil.findCommonParent(first, last);
    }

    public Project getProject() { return start.getProject(); }
    @Override public TextRange getTextRangeInElement() { return relativeRange; }
    @Override public ProblemHighlightType getHighlightType() { return highlight; }
    @Override public boolean isAfterEndOfLine() { return afterEndOfLine; }
    @Override public boolean showTooltip() { return showTooltip; }
    @Override public void setTextAttributes(TextAttributesKey key) { attributes = key; }
    public TextAttributesKey getEnforcedTextAttributes() { return attributes; }
    @Override public ProblemGroup getProblemGroup() { return group; }
    @Override public void setProblemGroup(ProblemGroup group) { this.group = group; }
    @Override public LocalQuickFix[] getFixes() { return (LocalQuickFix[]) super.getFixes(); }
    public Navigatable getNavigatable() { return navigatable; }
    public void setNavigatable(Navigatable element) { navigatable = element; }

    public VirtualFile getContainingFile() {
        var element = getPsiElement();
        var file = element == null ? null : anchorFile(element);
        return file == null ? null : file.getVirtualFile();
    }

    public TextRange getTextRangeForNavigation() { return getTextRange(); }
    public TextRange getTextRange() {
        var first = getStartElement();
        var last = getEndElement();
        if (first == null || last == null) return null;
        var range = first.getTextRange();
        if (range == null) return null;
        if (first != last) {
            var endRange = last.getTextRange();
            if (endRange == null) return null;
            range = range.union(endRange);
        } else if (relativeRange != null) {
            if (relativeRange.getEndOffset() > range.getLength()) return null;
            range = range.cutOut(relativeRange);
        }
        return afterEndOfLine ? TextRange.from(range.getEndOffset(), 0) : range;
    }

    @Override public int getLineNumber() { return linePosition(false); }
    public int getLineStartOffset() { return linePosition(true); }

    private int linePosition(boolean offset) {
        var range = getTextRange();
        var file = anchorFile(start);
        if (range == null || file == null) return -1;
        var text = file.getText();
        int line = 0;
        int lineStart = 0;
        int limit = Math.min(range.getStartOffset(), text.length());
        for (int i = 0; i < limit; i++) {
            char ch = text.charAt(i);
            if (ch == '\r' || ch == '\n') {
                if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                if (i >= limit) break;
                line++;
                lineStart = i + 1;
            }
        }
        return offset ? lineStart : line;
    }
}
