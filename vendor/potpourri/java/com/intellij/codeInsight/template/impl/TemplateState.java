package com.intellij.codeInsight.template.impl;

import com.intellij.codeInsight.template.Expression;
import com.intellij.codeInsight.template.ExpressionContext;
import com.intellij.codeInsight.template.Result;
import com.intellij.codeInsight.template.Template;
import com.intellij.codeInsight.template.TemplateEditingListener;
import com.intellij.codeInsight.template.TemplateManager;
import com.intellij.codeInsight.template.TextResult;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.RangeMarker;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.util.PairProcessor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class TemplateState extends TemplateStateBase implements Disposable {
    public static final Key<Boolean> TEMPLATE_RANGE_HIGHLIGHTER_KEY = Key.create("bridge.template.highlight");
    public static final Key<Boolean> FORCE_TEMPLATE_RUNNING = Key.create("bridge.template.force");

    private final TemplateManagerImpl manager;
    private final Application owner;
    private final Project project;
    private final TemplateImpl template;
    private final String selection;
    private final Map<String, String> values = new HashMap<>();
    private final Map<String, Result> results = new HashMap<>();
    private final List<Slot> segments = new ArrayList<>();
    private final List<Slot> stops = new ArrayList<>();
    private final List<TemplateEditingListener> listeners = new ArrayList<>();
    private final PairProcessor<? super String, ? super String> processor;
    private final DocumentListener changes = new DocumentListener() {
        @Override public void beforeDocumentChange(DocumentEvent event) {
            if (internalEdit || switching || active() == null) return;
            var range = active().range;
            pending = range.isValid() && event.getOffset() >= range.getStartOffset()
                    && event.getOffset() + event.getOldLength() <= range.getEndOffset() ? active() : null;
            cancelAfterEdit = pending == null;
        }
        @Override public void documentChanged(DocumentEvent event) {
            if (internalEdit || switching) return;
            if (cancelAfterEdit) {
                cancelAfterEdit = false;
                cancelTemplate();
            } else if (pending != null) {
                var changed = pending;
                pending = null;
                if (event.getOldLength() == 0) adjustCoincidentPoints(changed, event.getOffset(), event.getNewLength());
                queueUpdate();
            }
        }
    };
    private RangeMarker extent;
    private int current = -1;
    private Slot pending;
    private boolean cancelAfterEdit;
    private boolean internalEdit;
    private boolean switching;
    private boolean updateQueued;
    private boolean finished;
    private boolean disposed;

    TemplateState(TemplateManagerImpl manager, Application owner, Editor editor, TemplateImpl template,
            String selection, Map<String, String> predefined, PairProcessor<? super String, ? super String> processor) {
        super(editor, editor.getDocument());
        this.manager = manager;
        this.owner = owner;
        project = editor.getProject();
        this.template = template;
        this.selection = selection;
        this.processor = processor;
        if (predefined != null) values.putAll(predefined);
        values.put(Template.SELECTION, selection);
    }

    private static final class Slot {
        final String name;
        final int index;
        final int start;
        final int end;
        RangeMarker range;

        Slot(String name, int index, int start, int end) {
            this.name = name;
            this.index = index;
            this.start = start;
            this.end = end;
        }
    }

    void insert(int start, int end) {
        var literal = template.getTemplateText();
        var output = new StringBuilder(literal.length());
        var variables = new LinkedHashMap<String, Variable>();
        for (var variable : template.getVariables()) variables.putIfAbsent(variable.getName(), variable);
        int literalOffset = 0;
        var firstOccurrence = new LinkedHashMap<String, Slot>();
        for (int i = 0; i < template.getSegmentsCount(); i++) {
            int offset = template.getSegmentOffset(i);
            output.append(literal, literalOffset, offset);
            literalOffset = offset;
            String name = template.getSegmentName(i);
            int segmentStart = output.length();
            var variable = variables.get(name);
            if (!values.containsKey(name) && variable != null) {
                var context = new Context(start + output.length(), start, end);
                var result = evaluate(variable.getExpression(), context);
                if (result == null) result = evaluate(variable.getDefaultValueExpression(), context);
                if (result != null) {
                    results.put(name, result);
                    values.put(name, result.toString());
                }
            }
            String text = values.getOrDefault(name, "").replace("\r\n", "\n").replace('\r', '\n');
            output.append(text);
            var slot = new Slot(name, i, segmentStart, output.length());
            segments.add(slot);
            if (!TemplateImpl.INTERNAL_VARS_SET.contains(name)) firstOccurrence.putIfAbsent(name, slot);
        }
        output.append(literal, literalOffset, literal.length());
        for (var variable : variables.values()) {
            var slot = firstOccurrence.get(variable.getName());
            if (slot != null && !variable.skipOnStart() && (variable.isAlwaysStopAt() || !values.containsKey(slot.name))) stops.add(slot);
        }
        for (var slot : firstOccurrence.values()) if (!variables.containsKey(slot.name)) stops.add(slot);
        var document = getDocument();
        if (template.isInline()) {
            end = start + literal.length();
            if (end > document.getTextLength() || !document.getText(new TextRange(start, end)).equals(literal))
                throw new IllegalArgumentException("The inline template does not match the editor text");
        }
        int replacementEnd = end;
        performWrite(() -> document.replaceString(start, replacementEnd, output));
        extent = document.createRangeMarker(start, start + output.length());
        extent.setGreedyToLeft(true);
        extent.setGreedyToRight(true);
        for (var slot : segments) slot.range = document.createRangeMarker(start + slot.start, start + slot.end);
        document.addDocumentListener(changes);
        project.getMessageBus().syncPublisher(TemplateManager.TEMPLATE_STARTED_TOPIC).templateStarted(this);
        if (!isFinished()) nextTab();
    }

    private Result evaluate(Expression expression, Context context) {
        if (expression == null) return null;
        if (expression.requiresCommittedPSI()) PsiDocumentManager.getInstance(project).commitDocument(getDocument());
        return expression.calculateResult(context);
    }

    public Project getProject() { return project; }
    public boolean isToProcessTab() { return !finished && active() != null; }
    public TextRange getCurrentVariableRange() { return range(active()); }
    public TextRange getVariableRange(String name) {
        for (var slot : segments) if (slot.name.equals(name)) return range(slot);
        return null;
    }
    @Override public TextResult getVariableValue(String name) {
        String value = values.get(name);
        return value == null ? null : new TextResult(value);
    }
    public int getSegmentsCount() { return segments.size(); }
    public TextRange getSegmentRange(int index) { return range(segments.get(index)); }
    public boolean isFinished() { return finished; }
    @Override public boolean isDisposed() { return disposed; }
    @Override public TemplateImpl getTemplate() { return template; }

    public boolean requiresWriteAction() { return true; }
    public void performWrite(Runnable action) { owner.runWriteAction(action); }

    public PsiFile getPsiFile() {
        return disposed ? null : PsiDocumentManager.getInstance(project).getPsiFile(getDocument());
    }

    public ExpressionContext getCurrentExpressionContext() {
        var active = active();
        return active == null ? null : getExpressionContextForSegment(active.index);
    }

    public ExpressionContext getExpressionContextForSegment(int index) {
        var range = getSegmentRange(index);
        return range == null || extent == null || !extent.isValid() ? null
                : new Context(range.getStartOffset(), extent.getStartOffset(), extent.getEndOffset());
    }

    private Slot active() { return current >= 0 && current < stops.size() ? stops.get(current) : null; }

    private static TextRange range(Slot slot) {
        return slot == null || slot.range == null || !slot.range.isValid() ? null : slot.range.getTextRange();
    }

    private void queueUpdate() {
        if (updateQueued || finished) return;
        updateQueued = true;
        owner.invokeLater(() -> {
            updateQueued = false;
            if (!finished && active() != null) update();
        });
    }

    private void adjustCoincidentPoints(Slot edited, int insertion, int length) {
        for (var slot : segments) {
            if (slot.index <= edited.index || slot.range == null || !slot.range.isValid()) continue;
            if (slot.range.getStartOffset() == insertion && slot.range.getEndOffset() == insertion) {
                slot.range.dispose();
                slot.range = getDocument().createRangeMarker(insertion + length, insertion + length);
            }
        }
    }

    public void update() {
        if (finished || active() == null || internalEdit) return;
        var current = active();
        var range = range(current);
        if (range == null) { cancelTemplate(); return; }
        var document = getDocument();
        var text = document.getText(range);
        if (Objects.equals(values.put(current.name, text), text)) return;
        if (processor != null && !processor.process(current.name, text)) {
            cancelTemplate();
            return;
        }
        internalEdit = true;
        try {
            performWrite(() -> {
                for (int i = segments.size() - 1; i >= 0; i--) {
                    var copy = segments.get(i);
                    if (copy == current || !copy.name.equals(current.name)) continue;
                    var mirror = range(copy);
                    if (mirror == null || text.equals(document.getText(mirror))) continue;
                    copy.range.setGreedyToLeft(true);
                    copy.range.setGreedyToRight(true);
                    // An adjacent active slot should not absorb edits made to its mirror.
                    greedy(current, false);
                    document.replaceString(mirror.getStartOffset(), mirror.getEndOffset(), text);
                    if (mirror.isEmpty()) adjustCoincidentPoints(copy, mirror.getStartOffset(), text.length());
                    greedy(copy, false);
                    greedy(current, true);
                }
            });
        } finally { internalEdit = false; }
    }

    public void calcResults(boolean quick) { update(); }
    public int getCurrentVariableNumber() { return current; }
    public boolean isLastVariable() { return active() != null && current == stops.size() - 1; }
    public void previousTab() { if (!finished && current > 0) move(current - 1); }
    public void nextTab() { if (!finished) move(current + 1); }

    private void move(int next) {
        update();
        if (finished) return;
        if (next >= stops.size()) { gotoEnd(false); return; }
        var previous = active();
        if (previous != null) greedy(previous, false);
        int old = current;
        current = next;
        greedy(active(), true);
        focusCurrentHighlighter(true);
        for (var listener : List.copyOf(listeners)) {
            if (finished) break;
            listener.currentVariableChanged(this, template, old, current);
            if (!finished) listener.waitingForInput(template);
        }
    }

    private static void greedy(Slot slot, boolean value) {
        slot.range.setGreedyToLeft(value);
        slot.range.setGreedyToRight(value);
    }

    public void focusCurrentHighlighter(boolean moveCaret) {
        var active = active();
        var range = range(active);
        if (range == null) return;
        var editor = getEditor();
        switching = true;
        try {
            if (moveCaret) {
                editor.getCaretModel().moveToOffset(range.getStartOffset());
                editor.getSelectionModel().setSelection(range.getStartOffset(), range.getEndOffset());
                if (template.isScrollToTemplate()) editor.getScrollingModel().scrollToCaret(ScrollType.MAKE_VISIBLE);
            }
            var result = results.get(active.name);
            var file = result == null ? null : getPsiFile();
            if (file != null) result.handleFocused(file, getDocument(), range.getStartOffset(), range.getEndOffset());
        } finally { switching = false; }
    }

    public void gotoEnd() { gotoEnd(false); }
    public void gotoEnd(boolean brokenOff) {
        if (finished) return;
        update();
        if (finished) return;
        finished = true;
        try {
            for (var listener : List.copyOf(listeners)) listener.beforeTemplateFinished(this, template, brokenOff);
            if (!brokenOff && !getEditor().isDisposed()) {
                var range = getVariableRange(Template.END);
                if (range != null || extent != null && extent.isValid()) {
                    int offset = range == null ? extent.getEndOffset() : range.getStartOffset();
                    getEditor().getCaretModel().moveToOffset(offset);
                }
                getEditor().getSelectionModel().removeSelection();
            }
            for (var listener : List.copyOf(listeners)) listener.templateFinished(template, brokenOff);
        } finally { dispose(); }
    }

    public void cancelTemplate() {
        if (finished) return;
        finished = true;
        try {
            for (var listener : List.copyOf(listeners)) listener.templateCancelled(template);
        } finally { dispose(); }
    }

    @Override public void dispose() {
        if (disposed) return;
        disposed = true;
        finished = true;
        getDocument().removeDocumentListener(changes);
        for (var slot : segments) if (slot.range != null) slot.range.dispose();
        if (extent != null) extent.dispose();
        manager.ended(this);
        listeners.clear();
        getProperties().clear();
        setDocument(null);
    }

    public void addTemplateStateListener(TemplateEditingListener listener) {
        if (!disposed) listeners.add(Objects.requireNonNull(listener));
    }

    private final class Context implements ExpressionContext {
        private final int start;
        private final int templateStart;
        private final int templateEnd;

        Context(int start, int templateStart, int templateEnd) {
            this.start = start;
            this.templateStart = templateStart;
            this.templateEnd = templateEnd;
        }

        @Override public Project getProject() { return project; }
        @Override public Editor getEditor() { return TemplateState.this.getEditor(); }
        @Override public int getStartOffset() { return start; }
        @Override public int getTemplateStartOffset() { return templateStart; }
        @Override public int getTemplateEndOffset() { return templateEnd; }
        @SuppressWarnings("unchecked")
        @Override public <T> T getProperty(Key<T> key) {
            return (T) (key == SELECTION ? selection : getProperties().get(key));
        }
        @Override public PsiElement getPsiElementAtStartOffset() {
            var file = getPsiFile();
            return file == null ? null : file.findElementAt(start);
        }
        @Override public TextResult getVariableValue(String name) { return TemplateState.this.getVariableValue(name); }
    }
}
