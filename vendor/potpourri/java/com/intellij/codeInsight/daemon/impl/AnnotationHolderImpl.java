package com.intellij.codeInsight.daemon.impl;

import com.intellij.codeInsight.daemon.HighlightDisplayKey;
import com.intellij.codeInsight.daemon.QuickFixActionRegistrar;
import com.intellij.codeInsight.intention.CommonIntentionAction;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.lang.ASTNode;
import com.intellij.lang.annotation.Annotation;
import com.intellij.lang.annotation.AnnotationBuilder;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.AnnotationSession;
import com.intellij.lang.annotation.Annotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.lang.annotation.ProblemGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.util.SmartList;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

public final class AnnotationHolderImpl extends SmartList<Annotation> implements AnnotationHolder {
    private final AnnotationSession session;
    private final boolean batchMode;
    private final Set<Builder> pending = new HashSet<>();
    private Context context;

    private record Context(PsiElement element) {}

    public AnnotationHolderImpl(AnnotationSession session, boolean batchMode) {
        this.session = Objects.requireNonNull(session);
        this.batchMode = batchMode;
        context = new Context(session.getFile());
    }

    @Override public AnnotationSession getCurrentAnnotationSession() { return session; }
    @Override public boolean isBatchMode() { return batchMode; }

    public void runAnnotatorWithContext(PsiElement element, Annotator annotator) {
        Objects.requireNonNull(annotator);
        requireSameFile(element);
        var previous = context;
        var invocation = new Context(element);
        context = invocation;
        int before = size();
        try {
            ApplicationManager.getApplication().runReadAction(() -> {
                ProgressManager.checkCanceled();
                annotator.annotate(element, this);
                if (pending.stream().anyMatch(builder -> builder.owner == invocation))
                    throw new IllegalStateException("Annotation builder was not created by its annotator");
            });
        } catch (RuntimeException | Error failure) {
            subList(before, size()).clear();
            throw failure;
        } finally {
            pending.removeIf(builder -> builder.owner == invocation);
            context = previous;
        }
    }

    private void requireSameFile(PsiElement element) {
        var file = element instanceof PsiFile psiFile ? psiFile : element.getContainingFile();
        if (file != session.getFile()) throw new IllegalArgumentException("Annotation belongs to a different file");
        if (!element.isValid() || file.getProject() != null && file.getProject().isDisposed())
            throw new IllegalStateException("Annotation requires live PSI");
    }

    @Override public AnnotationBuilder newAnnotation(HighlightSeverity severity, String message) {
        return createBuilder(severity, Objects.requireNonNull(message));
    }

    @Override public AnnotationBuilder newSilentAnnotation(HighlightSeverity severity) { return createBuilder(severity, null); }

    private Builder createBuilder(HighlightSeverity severity, String message) {
        requireSameFile(context.element());
        var result = new Builder(context, severity, message);
        pending.add(result);
        return result;
    }

    public void assertAllAnnotationsCreated() {
        if (!pending.isEmpty()) throw new IllegalStateException("Unfinished annotation builders: " + pending.size());
    }

    private final class Builder implements AnnotationBuilder {
        private final Context owner;
        private final HighlightSeverity severity;
        private final String message;
        private final List<Consumer<Annotation>> fixes = new ArrayList<>();
        private final List<Consumer<? super QuickFixActionRegistrar>> lazy = new ArrayList<>();
        private ProblemHighlightType highlight = ProblemHighlightType.GENERIC_ERROR_OR_WARNING;
        private TextAttributesKey attributes;
        private TextAttributes enforced;
        private TextRange range;
        private String tooltip;
        private Boolean updateOnTyping;
        private ProblemGroup problemGroup;
        private GutterIconRenderer gutter;
        private boolean afterLine;
        private boolean fileLevel;

        private Builder(Context owner, HighlightSeverity severity, String message) {
            this.owner = owner;
            this.severity = Objects.requireNonNull(severity);
            this.message = message;
            tooltip = message == null ? null : "<html>" + StringUtil.escapeXmlEntities(message) + "</html>";
        }

        private void requireOpen() {
            if (context != owner || !pending.contains(this)) throw new IllegalStateException("Annotation builder is no longer active");
        }

        @Override public AnnotationBuilder range(TextRange range) {
            requireOpen();
            if (this.range != null) throw new IllegalStateException("Annotation range is already set");
            this.range = Objects.requireNonNull(range);
            return this;
        }
        @Override public AnnotationBuilder range(ASTNode node) {
            var element = node.getPsi();
            if (element != null) requireSameFile(element);
            return range(node.getTextRange());
        }
        @Override public AnnotationBuilder range(PsiElement element) { requireSameFile(element); return range(element.getTextRange()); }
        @Override public AnnotationBuilder afterEndOfLine() { requireOpen(); afterLine = true; return this; }
        @Override public AnnotationBuilder fileLevel() { requireOpen(); fileLevel = true; return this; }
        @Override public AnnotationBuilder gutterIconRenderer(GutterIconRenderer renderer) { requireOpen(); gutter = renderer; return this; }
        @Override public AnnotationBuilder problemGroup(ProblemGroup group) { requireOpen(); problemGroup = group; return this; }
        @Override public AnnotationBuilder enforcedTextAttributes(TextAttributes attributes) { requireOpen(); enforced = attributes; return this; }
        @Override public AnnotationBuilder textAttributes(TextAttributesKey key) { requireOpen(); attributes = key; return this; }
        @Override public AnnotationBuilder highlightType(ProblemHighlightType type) { requireOpen(); highlight = Objects.requireNonNull(type); return this; }
        @Override public AnnotationBuilder tooltip(String tooltip) { requireOpen(); this.tooltip = tooltip; return this; }
        @Override public AnnotationBuilder needsUpdateOnTyping() { return needsUpdateOnTyping(true); }
        @Override public AnnotationBuilder needsUpdateOnTyping(boolean update) { requireOpen(); updateOnTyping = update; return this; }
        @Override public AnnotationBuilder withFix(IntentionAction fix) { return newFix(fix).registerFix(); }
        @Override public AnnotationBuilder withFix(CommonIntentionAction fix) { return newFix(fix).registerFix(); }
        @Override public FixBuilder newFix(IntentionAction fix) { requireOpen(); return new Fix(fix, null, null); }
        @Override public FixBuilder newFix(CommonIntentionAction fix) {
            var intention = fix.asIntention();
            if (intention == null) throw new UnsupportedOperationException("This annotation fix has no intention action");
            return newFix(intention);
        }
        @Override public FixBuilder newLocalQuickFix(LocalQuickFix fix, ProblemDescriptor descriptor) {
            requireOpen();
            requireSameFile(Objects.requireNonNull(descriptor.getPsiElement()));
            return new Fix(null, Objects.requireNonNull(fix), descriptor);
        }
        @Override public AnnotationBuilder withLazyQuickFix(Consumer<? super QuickFixActionRegistrar> value) {
            requireOpen();
            lazy.add(Objects.requireNonNull(value));
            return this;
        }
        @Override public void create() { createAnnotation(); }

        @Override public Annotation createAnnotation() {
            requireOpen();
            requireSameFile(owner.element());
            var anchor = fileLevel ? session.getFile().getTextRange() : owner.element().getTextRange();
            var target = range == null ? anchor : range;
            if (!anchor.contains(target)) throw new IllegalArgumentException("Annotation range " + target + " is outside " + anchor);
            var annotation = new Annotation(target.getStartOffset(), target.getEndOffset(), severity, message, tooltip);
            annotation.setHighlightType(highlight);
            annotation.setAfterEndOfLine(afterLine);
            annotation.setFileLevelAnnotation(fileLevel);
            annotation.setTextAttributes(attributes);
            annotation.setEnforcedTextAttributes(enforced);
            annotation.setProblemGroup(problemGroup);
            annotation.setGutterIconRenderer(gutter);
            if (updateOnTyping != null) annotation.setNeedsUpdateOnTyping(updateOnTyping);
            for (var fix : fixes) fix.accept(annotation);
            annotation.registerLazyQuickFixes(lazy);
            pending.remove(this);
            add(annotation);
            return annotation;
        }

        private final class Fix implements FixBuilder {
            private final IntentionAction action;
            private final LocalQuickFix localFix;
            private final ProblemDescriptor descriptor;
            private TextRange fixRange;
            private HighlightDisplayKey key;
            private boolean interactive = true;
            private boolean batch;
            private boolean registered;

            private Fix(IntentionAction action, LocalQuickFix localFix, ProblemDescriptor descriptor) {
                this.action = action;
                this.localFix = localFix;
                this.descriptor = descriptor;
                if (localFix == null) Objects.requireNonNull(action);
            }

            private void requireUnregistered() {
                requireOpen();
                if (registered) throw new IllegalStateException("Annotation fix was already registered");
            }
            @Override public FixBuilder range(TextRange range) { requireUnregistered(); fixRange = Objects.requireNonNull(range); return this; }
            @Override public FixBuilder key(HighlightDisplayKey key) { requireUnregistered(); this.key = key; return this; }
            @Override public FixBuilder batch() { requireUnregistered(); batch = true; interactive = false; return this; }
            @Override public FixBuilder universal() { requireUnregistered(); batch = true; interactive = true; return this; }

            @Override public AnnotationBuilder registerFix() {
                requireUnregistered();
                if (fixRange != null && !session.getFile().getTextRange().contains(fixRange))
                    throw new IllegalArgumentException("Quick fix range is outside the annotated file");
                var batchFix = localFix == null && action instanceof LocalQuickFix local ? local : localFix;
                if (batch && batchFix == null) throw new IllegalStateException("A batch annotation fix requires a LocalQuickFix");
                fixes.add(annotation -> {
                    if (descriptor != null) {
                        if (interactive) annotation.registerFix(localFix, fixRange, key, descriptor);
                        if (batch) annotation.registerBatchFix(localFix, fixRange, key, descriptor);
                    } else {
                        if (interactive) annotation.registerFix(action, fixRange, key);
                        if (batch) annotation.registerBatchFix(action, batchFix, fixRange, key);
                    }
                });
                registered = true;
                return Builder.this;
            }
        }
    }
}
