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
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import potpourri.WindowPool;

public class ConsoleViewImpl implements ConsoleView {
    private static final int LIMIT = 32_768;
    private final JTextArea text = new JTextArea();
    private final JPanel component = new JPanel(new BorderLayout());
    private final JPanel links = new JPanel();
    private final Project project;
    private final List<Filter> filters = new ArrayList<>();
    private final StringBuilder output = new StringBuilder();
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
        if (disposed || value.isEmpty()) return;
        int start = Math.max(0, value.length() - LIMIT);
        if (start > 0 && Character.isLowSurrogate(value.charAt(start))) start++;
        output.append(value, start, value.length());
        int excess = output.length() - LIMIT;
        if (excess > 0) {
            if (Character.isLowSurrogate(output.charAt(excess))) excess++;
            output.delete(0, excess);
        }
        queueUpdate();
    }

    @Override public synchronized void clear() {
        if (disposed) return;
        output.setLength(0);
        queueUpdate();
    }

    private void queueUpdate() {
        if (scheduled) return;
        scheduled = true;
        SwingUtilities.invokeLater(this::showBuffer);
    }

    private void showBuffer() {
        String snapshot;
        List<Filter> activeFilters;
        synchronized (this) {
            scheduled = false;
            if (disposed) return;
            snapshot = output.toString();
            activeFilters = List.copyOf(filters);
        }
        text.setText(snapshot);
        text.setCaretPosition(snapshot.length());
        updateLinks(snapshot, activeFilters);
        changed.run();
    }

    private void updateLinks(String snapshot, List<Filter> activeFilters) {
        links.removeAll();
        int end = snapshot.length();
        for (int line = 0; line < 128 && end > 0 && !activeFilters.isEmpty() && links.getComponentCount() < 12; line++) {
            int start = snapshot.lastIndexOf('\n', end - 2) + 1;
            String content = snapshot.substring(start, end);
            for (Filter filter : activeFilters) {
                Filter.Result result = filter.applyFilter(content, end);
                if (result == null) continue;
                for (var item : result.getResultItems()) {
                    var hyperlink = item.getHyperlinkInfo();
                    int first = item.getHighlightStartOffset(), last = item.getHighlightEndOffset();
                    if (hyperlink == null || first < start || last <= first || last > end) continue;
                    JButton link = new JButton(snapshot.substring(first, last));
                    link.addActionListener(event -> {
                        if (project == null || !project.isDisposed()) hyperlink.navigate(project);
                    });
                    links.add(link);
                    if (links.getComponentCount() >= 12) break;
                }
                if (result.getNextAction() == Filter.NextAction.EXIT || links.getComponentCount() >= 12) break;
            }
            end = start;
        }
        links.setVisible(links.getComponentCount() != 0);
    }

    @Override public void scrollTo(int offset) {
        SwingUtilities.invokeLater(() ->
            text.setCaretPosition(Math.max(0, Math.min(offset, text.getDocument().getLength()))));
    }

    @Override public void printHyperlink(String label, HyperlinkInfo link) {
        print(label, ConsoleViewContentType.NORMAL_OUTPUT);
    }

    @Override public synchronized int getContentSize() { return output.length(); }

    @Override public synchronized void attachToProcess(ProcessHandler handler) {
        if (disposed) throw new IllegalStateException("Console is disposed");
        java.util.Objects.requireNonNull(handler);
        if (process == handler) return;
        if (process != null) process.removeProcessListener(processListener);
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
        filters.clear();
        output.setLength(0);
    }
}
