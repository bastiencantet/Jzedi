package com.intellij.execution.impl;

import com.intellij.execution.filters.Filter;
import com.intellij.execution.filters.HyperlinkInfo;
import com.intellij.execution.process.*;
import com.intellij.execution.ui.*;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataSink;
import com.intellij.openapi.actionSystem.UiCompatibleDataProvider;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import java.awt.BorderLayout;
import java.awt.Font;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import kotlin.jvm.internal.DefaultConstructorMarker;
import javax.swing.*;
import potpourri.WindowPool;

public class ConsoleViewImpl extends JPanel implements ConsoleView, ObservableConsoleView, UiCompatibleDataProvider {
    public static final Companion Companion = new Companion(null);
    public static final Key<ConsoleViewImpl> CONSOLE_VIEW_IN_EDITOR_VIEW = Key.create("bridge.console.editor");
    public static final Key<Boolean> IS_CONSOLE_DOCUMENT = Key.create("bridge.console.document");

    public static final class Companion {
        public Companion(DefaultConstructorMarker marker) {}
        public boolean isStickingToEnd(EditorEx editor) {
            return editor.getCaretModel().getOffset() == editor.getDocument().getTextLength();
        }
    }
    private static final int LIMIT = 32_768;
    private static final int LINK_LIMIT = 12;

    private record Link(long start, long end, HyperlinkInfo target, long openLineEnd) {
        boolean overlaps(Link other) { return start < other.end && other.start < end; }
    }

    private record Snapshot(String text, long offset, long linkFloor, long epoch, long revision,
                            List<Link> explicit, List<Filter> filters) {}

    private final EditorEx editor;
    private final JTextArea text;
    public final boolean isViewer;
    private final JPanel links = new JPanel();
    private final Project project;
    private final ClassLoader owner = WindowPool.pluginCallerLoader();
    private final CopyOnWriteArrayList<ChangeListener> changeListeners = new CopyOnWriteArrayList<>();
    private final List<AnAction> customActions = new ArrayList<>();
    private final List<Runnable> flushed = new ArrayList<>();
    private final List<Filter> filters = new ArrayList<>();
    private final StringBuilder output = new StringBuilder();
    private final ArrayDeque<Link> explicitLinks = new ArrayDeque<>();
    private List<Link> shownLinks = List.of();
    // Link ranges use absolute UTF-16 offsets so retaining a tail does not rebase them.
    private long offset;
    private long linkFloor;
    private long epoch;
    private long presentation;
    private long revision;
    private long shownRevision;
    private boolean paused;
    private boolean emulateCarriageReturn;
    private boolean ownModalityForUpdates;
    private boolean updateFoldings = true;
    private String helpId;
    private final Runnable changed = WindowPool.uiChangeNotifier();
    private ProcessHandler process;
    private ProcessListener processListener;
    private boolean scheduled;
    private boolean disposed;

    public ConsoleViewImpl(Project project, boolean viewer) {
        super(new BorderLayout());
        this.project = project;
        this.isViewer = viewer;
        editor = doCreateConsoleEditor();
        text = (JTextArea) editor.getContentComponent();
        editor.putUserData(CONSOLE_VIEW_IN_EDITOR_VIEW, this);
        editor.getDocument().putUserData(IS_CONSOLE_DOCUMENT, true);
        add(editor.getComponent(), BorderLayout.CENTER);
        add(links, BorderLayout.SOUTH);
        links.setVisible(false);
        text.setEditable(false);
        text.setFont(new Font(Font.MONOSPACED, Font.PLAIN, text.getFont().getSize()));
    }

    public ConsoleViewImpl(Project project, GlobalSearchScope scope, boolean viewer, boolean usePredefinedMessageFilters) {
        this(project, viewer);
        if (usePredefinedMessageFilters && project != null) {
            for (var provider : com.intellij.execution.filters.ConsoleFilterProvider.FILTER_PROVIDERS.getExtensionList())
                for (var filter : provider.getDefaultFilters(project)) addMessageFilter(filter);
        }
    }

    protected EditorEx doCreateConsoleEditor() {
        var factory = EditorFactory.getInstance();
        return (EditorEx)factory.createEditor(factory.createDocument(""), project, com.intellij.openapi.editor.EditorKind.CONSOLE);
    }

    @Override public JComponent getComponent() { return this; }
    @Override public JComponent getPreferredFocusableComponent() { return text; }
    public Editor getEditor() { return editor; }
    public Project getProject() { return project; }
    public synchronized String getText() { return output.toString(); }
    @Override public void uiDataSnapshot(DataSink sink) {
        sink.set(CommonDataKeys.PROJECT, project);
        if (!editor.isDisposed()) sink.set(CommonDataKeys.EDITOR, editor);
    }
    public void setUseOwnModalityForUpdates(boolean value) { ownModalityForUpdates = value; }
    public boolean getUseOwnModalityForUpdates() { return ownModalityForUpdates; }
    public void setUpdateFoldingsEnabled(boolean value) { updateFoldings = value; }
    public void setEmulateCarriageReturn(boolean value) { emulateCarriageReturn = value; }
    @Override public void setHelpId(String value) { helpId = value; }
    public String getHelpId() { return helpId; }

    @Override public void addChangeListener(ChangeListener listener, Disposable parent) {
        changeListeners.add(Objects.requireNonNull(listener));
        if (!Disposer.tryRegister(parent, () -> changeListeners.remove(listener))) changeListeners.remove(listener);
    }

    public synchronized void clearMessageFilters() { filters.clear(); queueUpdate(); }
    @Override public void allowHeavyFilters() { rehighlightHyperlinksAndFoldings(); }
    public synchronized void rehighlightHyperlinksAndFoldings() { queueUpdate(); }
    public void foldImmediately() { if (updateFoldings) updateFoldings(0, getContentSize()); }


    @Override public synchronized void addMessageFilter(Filter filter) {
        if (disposed) return;
        filters.add(java.util.Objects.requireNonNull(filter));
        if (!output.isEmpty()) queueUpdate();
    }

    @Override public void print(String value, ConsoleViewContentType type) { print(value, type, null); }

    public void print(String value, ConsoleViewContentType type, HyperlinkInfo link) {
        Objects.requireNonNull(type);
        synchronized (this) {
            if (disposed || value.isEmpty()) return;
            append(value, link);
        }
        for (var listener : changeListeners) {
            listener.textAdded(value, type);
            listener.contentAdded(List.of(type));
        }
    }

    @Override public void printHyperlink(String label, HyperlinkInfo link) {
        print(label, ConsoleViewContentType.NORMAL_OUTPUT, link);
    }

    private long outputEnd() { return offset + output.length(); }

    private void append(String value, HyperlinkInfo target) {
        if (emulateCarriageReturn && value.indexOf('\r') >= 0) {
            var normalized = value.replace("\r\n", "\n");
            if (normalized.indexOf('\r') >= 0) {
                for (int i = 0; i < normalized.length(); i++) {
                    char next = normalized.charAt(i);
                    if (next == '\r') {
                        output.setLength(output.lastIndexOf("\n") + 1);
                        forgetLinks();
                    } else output.append(next);
                }
                if (output.length() > LIMIT) {
                    int excess = output.length() - LIMIT;
                    offset += excess;
                    output.delete(0, excess);
                }
                revision++;
                queueUpdate();
                return;
            }
            value = normalized;
        }
        int skip = Math.max(0, value.length() - LIMIT);
        if (skip > 0) {
            if (Character.isLowSurrogate(value.charAt(skip))) skip++;
            offset = outputEnd() + skip;
            output.setLength(0);
        }
        long first = outputEnd();
        output.append(value, skip, value.length());
        int excess = output.length() - LIMIT;
        if (excess > 0) {
            if (Character.isLowSurrogate(output.charAt(excess))) excess++;
            offset += excess;
            output.delete(0, excess);
        }
        while (!explicitLinks.isEmpty() && explicitLinks.peekFirst().start() < offset)
            explicitLinks.removeFirst();
        if (target != null && skip == 0 && first >= offset) {
            if (explicitLinks.size() == LINK_LIMIT) explicitLinks.removeFirst();
            explicitLinks.addLast(new Link(first, outputEnd(), target, -1));
        }
        revision++;
        queueUpdate();
    }

    private void forgetLinks() {
        epoch++;
        presentation++;
        // A replacement may keep the old text visible, but filters must not revive its links.
        linkFloor = outputEnd();
        explicitLinks.clear();
        shownLinks = List.of();
    }

    @Override public synchronized void clear() {
        if (disposed) return;
        offset = outputEnd();
        output.setLength(0);
        forgetLinks();
        revision++;
        queueUpdate();
    }

    private void queueUpdate() {
        if (scheduled || paused || disposed) return;
        scheduled = true;
        SwingUtilities.invokeLater(() -> {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try { thread.setContextClassLoader(owner); showBuffer(); }
            finally { thread.setContextClassLoader(previous); }
        });
    }

    private void showBuffer() {
        Snapshot snapshot;
        synchronized (this) {
            scheduled = false;
            if (disposed || paused) return;
            var explicit = new ArrayList<Link>(explicitLinks.size());
            explicitLinks.descendingIterator().forEachRemaining(explicit::add);
            snapshot = new Snapshot(output.toString(), offset, linkFloor, epoch, revision,
                    explicit, List.copyOf(filters));
        }
        var available = collectLinks(snapshot);
        long token;
        synchronized (this) {
            if (disposed || epoch != snapshot.epoch()) return;
            token = ++presentation;
            shownLinks = available;
        }
        text.setText(snapshot.text());
        text.setCaretPosition(snapshot.text().length());
        links.removeAll();
        for (int i = 0; i < available.size(); i++) {
            var link = available.get(i);
            int start = (int) (link.start() - snapshot.offset());
            int end = (int) (link.end() - snapshot.offset());
            var button = new JButton(snapshot.text().substring(start, end));
            int index = i;
            button.addActionListener(event -> activateLink(token, index));
            links.add(button);
        }
        links.setVisible(!available.isEmpty());
        List<Runnable> ready = List.of();
        synchronized (this) {
            shownRevision = snapshot.revision;
            if (shownRevision == revision) {
                ready = List.copyOf(flushed);
                flushed.clear();
            }
        }
        changed.run();
        ready.forEach(Runnable::run);
    }

    @Override public synchronized boolean canPause() { return !disposed; }
    @Override public synchronized boolean isOutputPaused() { return paused; }
    @Override public synchronized boolean hasDeferredOutput() { return shownRevision != revision; }
    @Override public synchronized void setOutputPaused(boolean value) {
        if (disposed || paused == value) return;
        paused = value;
        if (!paused) queueUpdate();
    }
    @Override public void performWhenNoDeferredOutput(Runnable action) {
        Objects.requireNonNull(action);
        synchronized (this) {
            if (disposed) return;
            if (hasDeferredOutput()) { flushed.add(action); return; }
        }
        if (SwingUtilities.isEventDispatchThread()) action.run();
        else SwingUtilities.invokeLater(action);
    }
    public void flushDeferredText() {
        if (SwingUtilities.isEventDispatchThread()) showBuffer();
        else com.intellij.openapi.application.ApplicationManager.getApplication().invokeAndWait(this::showBuffer);
    }
    public void waitAllRequests() { flushDeferredText(); }
    public void scrollToEnd() { requestScrollingToEnd(); }
    @Override public void requestScrollingToEnd() { scrollTo(getContentSize()); }


    private static List<Link> collectLinks(Snapshot snapshot) {
        var resultLinks = new ArrayList<>(snapshot.explicit());
        String value = snapshot.text();
        int floor = (int) Math.max(0, snapshot.linkFloor() - snapshot.offset());
        int end = value.length();
        for (int line = 0; line < 128 && end > floor && !snapshot.filters().isEmpty()
                && resultLinks.size() < LINK_LIMIT; line++) {
            int start = Math.max(floor, value.lastIndexOf('\n', end - 2) + 1);
            String content = value.substring(start, end);
            // An append can change how a filter interprets a previously unterminated line.
            long openLineEnd = end == value.length() && value.charAt(end - 1) != '\n'
                    ? snapshot.offset() + end : -1;
            for (Filter filter : snapshot.filters()) {
                Filter.Result result = filter.applyFilter(content, end);
                if (result == null) continue;
                for (var item : result.getResultItems()) {
                    var hyperlink = item.getHyperlinkInfo();
                    int first = item.getHighlightStartOffset(), last = item.getHighlightEndOffset();
                    if (hyperlink == null || first < start || last <= first || last > end) continue;
                    var link = new Link(snapshot.offset() + first, snapshot.offset() + last,
                            hyperlink, openLineEnd);
                    if (snapshot.explicit().stream().anyMatch(link::overlaps)) continue;
                    resultLinks.add(link);
                    if (resultLinks.size() >= LINK_LIMIT) break;
                }
                if (result.getNextAction() == Filter.NextAction.EXIT || resultLinks.size() >= LINK_LIMIT) break;
            }
            end = start;
        }
        return resultLinks;
    }

    private void activateLink(long token, int index) {
        HyperlinkInfo target;
        synchronized (this) {
            if (disposed || token != presentation || index >= shownLinks.size()) return;
            var link = shownLinks.get(index);
            if (link.start() < offset || (link.openLineEnd() >= 0 && link.openLineEnd() != outputEnd())) return;
            target = link.target();
        }
        if (project == null || !project.isDisposed()) target.navigate(project);
    }

    @Override public void scrollTo(int offset) {
        SwingUtilities.invokeLater(() ->
            text.setCaretPosition(Math.max(0, Math.min(offset, text.getDocument().getLength()))));
    }

    @Override public synchronized int getContentSize() { return output.length(); }

    @Override public synchronized void attachToProcess(ProcessHandler handler) {
        if (disposed) throw new IllegalStateException("Console is disposed");
        java.util.Objects.requireNonNull(handler);
        if (process == handler) return;
        if (process != null) {
            process.removeProcessListener(processListener);
            forgetLinks();
            queueUpdate();
        }
        process = handler;
        processListener = new ProcessListener() {
            @Override public void onTextAvailable(ProcessEvent event, Key<?> type) {
                synchronized (ConsoleViewImpl.this) {
                    // A dispatch can still hold the previous listener after it was removed.
                    if (processListener == this && event.getProcessHandler() == handler)
                        print(event.getText(), ConsoleViewContentType.getConsoleViewType(type));
                }
            }
        };
        handler.addProcessListener(processListener);
    }

    public synchronized void addCustomConsoleAction(AnAction action) { customActions.add(Objects.requireNonNull(action)); }

    @Override public synchronized AnAction[] createConsoleActions() {
        var actions = new ArrayList<>(customActions);
        actions.add(new AnAction("Clear Console") {
            @Override public void update(AnActionEvent event) {
                event.getPresentation().setEnabled(getContentSize() != 0);
            }
            @Override public void actionPerformed(AnActionEvent event) { clear(); }
        });
        return actions.toArray(AnAction[]::new);
    }

    public synchronized boolean isRunning() {
        return process != null && process.isStartNotified() && !process.isProcessTerminated();
    }

    public void type(Editor source, String value) {
        ProcessHandler handler;
        synchronized (this) { handler = process; }
        if (source != editor || isViewer || handler == null || handler.isProcessTerminated()) return;
        var stream = handler.getProcessInput();
        if (stream == null) return;
        var charset = handler instanceof BaseProcessHandler<?> nativeHandler ? nativeHandler.getCharset() : java.nio.charset.StandardCharsets.UTF_8;
        try {
            stream.write(value.getBytes(charset));
            stream.flush();
        } catch (java.io.IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
        print(value, ConsoleViewContentType.USER_INPUT);
    }

    protected void updateFoldings(int start, int end) {
        // This console displays plain text and has no folding model.
    }

    @Override public synchronized void dispose() {
        if (disposed) return;
        disposed = true;
        if (process != null) process.removeProcessListener(processListener);
        process = null;
        processListener = null;
        forgetLinks();
        filters.clear();
        flushed.clear();
        customActions.clear();
        changeListeners.clear();
        output.setLength(0);
        if (SwingUtilities.isEventDispatchThread()) disposeEditor();
        else SwingUtilities.invokeLater(this::disposeEditor);
    }

    protected void disposeEditor() {
        if (editor.isDisposed()) return;
        // The detached console retains its last rendered frame, never its pending process output.
        String rendered = text.getText();
        editor.putUserData(CONSOLE_VIEW_IN_EDITOR_VIEW, null);
        try {
            EditorFactory.getInstance().releaseEditor(editor);
        } finally {
            text.setText(rendered);
        }
    }
}
