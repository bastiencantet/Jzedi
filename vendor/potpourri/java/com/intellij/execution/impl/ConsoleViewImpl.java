package com.intellij.execution.impl;

import com.intellij.execution.filters.Filter;
import com.intellij.execution.filters.HyperlinkInfo;
import com.intellij.execution.process.*;
import com.intellij.execution.ui.*;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import java.awt.BorderLayout;
import java.awt.Font;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import potpourri.WindowPool;

public class ConsoleViewImpl implements ConsoleView {
    private static final int LIMIT = 32_768;
    private static final int LINK_LIMIT = 12;

    private record Link(long start, long end, HyperlinkInfo target, long openLineEnd) {
        boolean overlaps(Link other) { return start < other.end && other.start < end; }
    }

    private record Snapshot(String text, long offset, long linkFloor, long epoch,
                            List<Link> explicit, List<Filter> filters) {}

    private final JTextArea text = new JTextArea();
    private final JPanel component = new JPanel(new BorderLayout());
    private final JPanel links = new JPanel();
    private final Project project;
    private final List<Filter> filters = new ArrayList<>();
    private final StringBuilder output = new StringBuilder();
    private final ArrayDeque<Link> explicitLinks = new ArrayDeque<>();
    private List<Link> shownLinks = List.of();
    // Link ranges use absolute UTF-16 offsets so retaining a tail does not rebase them.
    private long offset;
    private long linkFloor;
    private long epoch;
    private long presentation;
    private final Runnable changed = WindowPool.uiChangeNotifier();
    private ProcessHandler process;
    private ProcessListener processListener;
    private boolean scheduled;
    private boolean disposed;

    public ConsoleViewImpl(Project project, boolean viewer) {
        this.project = project;
        component.add(new JScrollPane(text), BorderLayout.CENTER);
        component.add(links, BorderLayout.SOUTH);
        links.setVisible(false);
        text.setEditable(false);
        text.setFont(new Font(Font.MONOSPACED, Font.PLAIN, text.getFont().getSize()));
    }

    @Override public JComponent getComponent() { return component; }
    @Override public JComponent getPreferredFocusableComponent() { return text; }
    public Editor getEditor() { return null; }

    @Override public synchronized void addMessageFilter(Filter filter) {
        if (disposed) return;
        filters.add(java.util.Objects.requireNonNull(filter));
        if (!output.isEmpty()) queueUpdate();
    }

    @Override public synchronized void print(String value, ConsoleViewContentType type) {
        append(value, null);
    }

    @Override public synchronized void printHyperlink(String label, HyperlinkInfo link) {
        append(label, link);
    }

    private long outputEnd() { return offset + output.length(); }

    private void append(String value, HyperlinkInfo target) {
        if (disposed || value.isEmpty()) return;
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
        queueUpdate();
    }

    private void queueUpdate() {
        if (scheduled) return;
        scheduled = true;
        SwingUtilities.invokeLater(this::showBuffer);
    }

    private void showBuffer() {
        Snapshot snapshot;
        synchronized (this) {
            scheduled = false;
            if (disposed) return;
            var explicit = new ArrayList<Link>(explicitLinks.size());
            explicitLinks.descendingIterator().forEachRemaining(explicit::add);
            snapshot = new Snapshot(output.toString(), offset, linkFloor, epoch,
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
        changed.run();
    }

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

    @Override public AnAction[] createConsoleActions() {
        return new AnAction[]{new AnAction("Clear Console") {
            @Override public void update(AnActionEvent event) {
                event.getPresentation().setEnabled(getContentSize() != 0);
            }
            @Override public void actionPerformed(AnActionEvent event) { clear(); }
        }};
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
        output.setLength(0);
    }
}
