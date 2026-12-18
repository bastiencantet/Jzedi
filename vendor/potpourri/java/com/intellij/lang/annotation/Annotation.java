package com.intellij.lang.annotation;

import com.intellij.codeInsight.daemon.HighlightDisplayKey;
import com.intellij.codeInsight.daemon.QuickFixActionRegistrar;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.codeInspection.InspectionManager;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.HighlighterColors;
import com.intellij.openapi.editor.colors.CodeInsightColors;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Segment;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiFile;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

public final class Annotation implements Segment {
    private final TextRange range;
    private final HighlightSeverity severity;
    private final String message;
    private String tooltip;
    private ProblemHighlightType highlight = ProblemHighlightType.GENERIC_ERROR_OR_WARNING;
    private TextAttributesKey attributes;
    private TextAttributes enforcedAttributes;
    private GutterIconRenderer gutter;
    private ProblemGroup problemGroup;
    private Boolean updateOnTyping;
    private boolean afterEndOfLine;
    private boolean fileLevel;
    private final List<QuickFixInfo> fixes = new ArrayList<>();
    private final List<QuickFixInfo> batchFixes = new ArrayList<>();
    private List<Consumer<? super QuickFixActionRegistrar>> lazyFixes = List.of();

    public Annotation(int startOffset, int endOffset, HighlightSeverity severity, String message, String tooltip) {
        range = new TextRange(startOffset, endOffset);
        this.severity = Objects.requireNonNull(severity);
        this.message = message;
        this.tooltip = tooltip;
    }

    @Override public int getStartOffset() { return range.getStartOffset(); }
    @Override public int getEndOffset() { return range.getEndOffset(); }
    public HighlightSeverity getSeverity() { return severity; }
    public String getMessage() { return message; }
    public String getTooltip() { return tooltip; }
    public void setTooltip(String value) { tooltip = value; }
    public ProblemHighlightType getHighlightType() { return highlight; }
    public void setHighlightType(ProblemHighlightType type) { highlight = Objects.requireNonNull(type); }
    public void setTextAttributes(TextAttributesKey key) { attributes = key; }
    public TextAttributes getEnforcedTextAttributes() { return enforcedAttributes; }
    public void setEnforcedTextAttributes(TextAttributes value) { enforcedAttributes = value; }
    public boolean needsUpdateOnTyping() { return updateOnTyping == null ? severity != HighlightSeverity.INFORMATION : updateOnTyping; }
    public void setNeedsUpdateOnTyping(boolean value) { updateOnTyping = value; }
    public boolean isAfterEndOfLine() { return afterEndOfLine; }
    public void setAfterEndOfLine(boolean value) { afterEndOfLine = value; }
    public boolean isFileLevelAnnotation() { return fileLevel; }
    public void setFileLevelAnnotation(boolean value) { fileLevel = value; }
    public GutterIconRenderer getGutterIconRenderer() { return gutter; }
    public void setGutterIconRenderer(GutterIconRenderer value) { gutter = value; }
    public ProblemGroup getProblemGroup() { return problemGroup; }
    public void setProblemGroup(ProblemGroup group) { problemGroup = group; }

    public TextAttributesKey getTextAttributes() {
        if (attributes != null) return attributes;
        return switch (highlight) {
            case LIKE_UNKNOWN_SYMBOL, GENERIC_ERROR -> CodeInsightColors.WRONG_REFERENCES_ATTRIBUTES;
            case LIKE_DEPRECATED, LIKE_MARKED_FOR_REMOVAL -> CodeInsightColors.DEPRECATED_ATTRIBUTES;
            case LIKE_UNUSED_SYMBOL -> CodeInsightColors.NOT_USED_ELEMENT_ATTRIBUTES;
            case ERROR -> CodeInsightColors.ERRORS_ATTRIBUTES;
            case WARNING -> CodeInsightColors.WARNINGS_ATTRIBUTES;
            case WEAK_WARNING -> CodeInsightColors.WEAK_WARNING_ATTRIBUTES;
            case GENERIC_ERROR_OR_WARNING -> severityAttributes();
            default -> HighlighterColors.NO_HIGHLIGHTING;
        };
    }

    private TextAttributesKey severityAttributes() {
        if (severity.equals(HighlightSeverity.ERROR)) return CodeInsightColors.ERRORS_ATTRIBUTES;
        if (severity.equals(HighlightSeverity.WARNING)) return CodeInsightColors.WARNINGS_ATTRIBUTES;
        if (severity.equals(HighlightSeverity.WEAK_WARNING)) return CodeInsightColors.WEAK_WARNING_ATTRIBUTES;
        return HighlighterColors.NO_HIGHLIGHTING;
    }

    public void registerFix(IntentionAction fix) { registerFix(fix, null); }
    public void registerFix(IntentionAction fix, TextRange range) { registerFix(fix, range, null); }
    public void registerFix(IntentionAction fix, TextRange range, HighlightDisplayKey key) {
        fixes.add(new QuickFixInfo(fix, range == null ? this.range : range, key, null));
    }

    public void registerFix(LocalQuickFix fix, TextRange range, HighlightDisplayKey key, ProblemDescriptor descriptor) {
        var intention = new DescriptorFix(fix, descriptor);
        registerFix(intention, range, key);
    }

    public void registerBatchFix(LocalQuickFix fix, TextRange range, HighlightDisplayKey key, ProblemDescriptor descriptor) {
        registerBatchFix(new DescriptorFix(fix, descriptor), fix, range, key);
    }

    public <T extends IntentionAction & LocalQuickFix> void registerBatchFix(T fix, TextRange range, HighlightDisplayKey key) {
        registerBatchFix(fix, fix, range, key);
    }

    public void registerBatchFix(IntentionAction action, LocalQuickFix fix, TextRange range, HighlightDisplayKey key) {
        batchFixes.add(new QuickFixInfo(action, range == null ? this.range : range, key, Objects.requireNonNull(fix)));
    }

    public <T extends IntentionAction & LocalQuickFix> void registerUniversalFix(T fix, TextRange range, HighlightDisplayKey key) {
        registerFix(fix, range, key);
        registerBatchFix(fix, range, key);
    }

    public List<QuickFixInfo> getQuickFixes() { return fixes.isEmpty() ? null : List.copyOf(fixes); }
    public List<QuickFixInfo> getBatchFixes() { return batchFixes.isEmpty() ? null : List.copyOf(batchFixes); }
    public List<Consumer<? super QuickFixActionRegistrar>> getLazyQuickFixes() { return lazyFixes; }
    public void registerLazyQuickFixes(List<Consumer<? super QuickFixActionRegistrar>> values) { lazyFixes = List.copyOf(values); }

    @Override public String toString() { return severity + " " + range + (message == null ? "" : " " + message); }

    public static final class QuickFixInfo {
        public final IntentionAction quickFix;
        public final TextRange textRange;
        public final HighlightDisplayKey key;
        private final LocalQuickFix localFix;

        private QuickFixInfo(IntentionAction fix, TextRange range, HighlightDisplayKey key, LocalQuickFix localFix) {
            quickFix = Objects.requireNonNull(fix);
            textRange = range;
            this.key = key;
            this.localFix = localFix;
        }

        public LocalQuickFix getLocalQuickFix() {
            if (localFix != null) return localFix;
            if (quickFix instanceof DescriptorFix descriptor) return descriptor.fix();
            return quickFix instanceof LocalQuickFix fix ? fix : null;
        }
        @Override public String toString() { return quickFix.getText(); }
    }

    private record DescriptorFix(LocalQuickFix fix, ProblemDescriptor descriptor) implements IntentionAction {
        @Override public String getText() { return fix.getName(); }
        @Override public String getFamilyName() { return fix.getFamilyName(); }
        @Override public boolean startInWriteAction() { return fix.startInWriteAction(); }
        @Override public boolean isAvailable(Project project, Editor editor, PsiFile file) {
            var element = descriptor.getPsiElement();
            return element != null && element.isValid() && element.getProject() == project
                    && (element == file || element.getContainingFile() == file);
        }
        @Override public void invoke(Project project, Editor editor, PsiFile file) {
            if (!isAvailable(project, editor, file)) throw new IllegalStateException("The annotation quick fix is stale");
            InspectionManager.getInstance(project).applyFix(descriptor, fix);
        }
    }
}
