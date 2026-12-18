package com.intellij.codeInsight.completion;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.patterns.ElementPattern;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** A synchronous completion query and the candidates eligible for insertion into its editor. */
public final class CompletionSession {
    private final CompletionParameters parameters;
    private final long stamp;
    private final int start;
    private final String prefix;
    private final List<CompletionResult> results;
    private final List<String> advertisements;
    private final List<ElementPattern<String>> restartPatterns;
    private final boolean restartIfEmpty;

    CompletionSession(CompletionParameters parameters, long stamp, int start, String prefix,
                      List<CompletionResult> results, CompletionService.Requests requests) {
        this.parameters = parameters;
        this.stamp = stamp;
        this.start = start;
        this.prefix = prefix;
        this.results = List.copyOf(results);
        advertisements = List.copyOf(requests.advertisements);
        restartPatterns = List.copyOf(requests.restartPatterns);
        restartIfEmpty = requests.restartIfEmpty;
    }

    public CompletionParameters getParameters() { return parameters; }
    public int getLookupStart() { return start; }
    public String getPrefix() { return prefix; }
    public List<CompletionResult> getResults() { return results; }

    public boolean isCurrent() {
        var editor = parameters.getEditor();
        var caret = editor.getCaretModel().getCurrentCaret();
        return !editor.isDisposed() && caret.isValid() && editor.getDocument().getModificationStamp() == stamp
                && caret.getSelectionEnd() == parameters.getOffset() && parameters.getOriginalFile().isValid();
    }
    public List<String> getAdvertisements() { return advertisements; }
    public boolean shouldRestart(String updatedPrefix) {
        Objects.requireNonNull(updatedPrefix);
        if (prefix.equals(updatedPrefix)) return false;
        for (var pattern : restartPatterns) {
            if (pattern.accepts(updatedPrefix)) return true;
        }
        if (!restartIfEmpty) return false;
        for (var match : results) {
            if (match.getPrefixMatcher().cloneWithPrefix(updatedPrefix).prefixMatches(match.getLookupElement())) return false;
        }
        return true;
    }

    public void insert(CompletionResult choice, char completionChar) {
        if (choice == null || !results.contains(choice)) throw new IllegalArgumentException("Result is outside this completion session");
        var editor = parameters.getEditor();
        var document = editor.getDocument();
        var file = parameters.getOriginalFile();
        var project = file.getProject();
        if (project == null || project != editor.getProject() || project.isDisposed())
            throw new IllegalStateException("Completion editor and PSI must belong to the same open project");

        verifyWritable(choice, document);
        var later = new AtomicReference<Runnable>();
        WriteCommandAction.runWriteCommandAction(project, "Insert Completion", null, () -> {
            verifyWritable(choice, document);
            var activeCaret = editor.getCaretModel().getCurrentCaret();
            int offset = parameters.getOffset();
            int replacementStart = replacementStart(choice, document, activeCaret);
            int selectionEnd = activeCaret.hasSelection() ? activeCaret.getSelectionEnd() : offset;
            int replacementEnd = completionChar == '\t'
                    ? CompletionInitializationContext.calcDefaultIdentifierEnd(editor, selectionEnd)
                    : selectionEnd;
            later.set(insert(choice.getLookupElement(), completionChar, document, activeCaret,
                    replacementStart, selectionEnd, replacementEnd));
        }, file);
        if (later.get() != null)
            ApplicationManager.getApplication().invokeLater(later.get(), ignored -> project.isDisposed());
    }

    private void verifyWritable(CompletionResult choice, Document document) {
        ProgressManager.checkCanceled();
        var editor = parameters.getEditor();
        var caret = editor.getCaretModel().getCurrentCaret();
        if (editor.isDisposed() || !caret.isValid() || document.getModificationStamp() != stamp ||
                (!caret.hasSelection() ? caret.getOffset() : caret.getSelectionEnd()) != parameters.getOffset() ||
                !parameters.getOriginalFile().isValid() || !choice.getLookupElement().isValid())
            throw new IllegalStateException("Completion result is stale");
        if (editor.isViewer() || !document.isWritable())
            throw new IllegalStateException("Completion requires a writable editor");
    }

    private int replacementStart(CompletionResult choice, Document document, Caret caret) {
        if (caret.hasSelection()) return caret.getSelectionStart();
        String resultPrefix = choice.getPrefixMatcher().getPrefix();
        int candidate = parameters.getOffset() - resultPrefix.length();
        if (candidate >= 0 && document.getText().regionMatches(true, candidate, resultPrefix, 0, resultPrefix.length())) {
            return candidate;
        }
        return start;
    }

    private Runnable insert(LookupElement element, char completionChar, Document document, Caret caret,
                            int start, int selectionEnd, int end) {
        var offsets = new OffsetMap(document);
        try {
            offsets.addOffset(CompletionInitializationContext.START_OFFSET, start);
            offsets.addOffset(CompletionInitializationContext.SELECTION_END_OFFSET, selectionEnd);
            offsets.addOffset(CompletionInitializationContext.IDENTIFIER_END_OFFSET, end);
            offsets.addOffset(InsertionContext.TAIL_OFFSET, end);
            var context = new InsertionContext(offsets, completionChar, new LookupElement[]{element},
                    parameters.getOriginalFile(), parameters.getEditor(), InsertionContext.shouldAddCompletionChar(completionChar));
            document.replaceString(start, end, element.getLookupString());
            caret.moveToOffset(context.getTailOffset());
            caret.removeSelection();
            element.handleInsert(context);
            if (context.shouldAddCompletionChar()) {
                int tail = context.getTailOffset();
                document.insertString(tail, String.valueOf(completionChar));
                caret.moveToOffset(context.getTailOffset());
            }
            return context.getLaterRunnable();
        } finally {
            offsets.dispose();
        }
    }
}
