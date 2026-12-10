package com.intellij.execution.impl;

import com.intellij.execution.filters.HyperlinkInfo;
import com.intellij.execution.process.*;
import com.intellij.execution.ui.*;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import java.awt.Font;
import javax.swing.*;
import potpourri.WindowPool;

public class ConsoleViewImpl implements ConsoleView {
    private static final int LIMIT = 32_768;
    private final JTextArea text = new JTextArea();
    private final JScrollPane component = new JScrollPane(text);
    private final StringBuilder output = new StringBuilder();
    private final Runnable changed = WindowPool.uiChangeNotifier();
    private final ProcessListener processListener = new ProcessListener() {
        @Override public void onTextAvailable(ProcessEvent event, Key<?> type) {
            print(event.getText(), ConsoleViewContentType.getConsoleViewType(type));
        }
    };
    private ProcessHandler process;
    private boolean scheduled;
    private boolean disposed;

    public ConsoleViewImpl(Project project, boolean viewer) {
        text.setEditable(false);
        text.setFont(new Font(Font.MONOSPACED, Font.PLAIN, text.getFont().getSize()));
    }

    @Override public JComponent getComponent() { return component; }
    @Override public JComponent getPreferredFocusableComponent() { return text; }
    public Editor getEditor() { return null; }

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
        synchronized (this) {
            scheduled = false;
            if (disposed) return;
            snapshot = output.toString();
        }
        text.setText(snapshot);
        text.setCaretPosition(snapshot.length());
        changed.run();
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
        if (process != null) process.removeProcessListener(processListener);
        process = java.util.Objects.requireNonNull(handler);
        process.addProcessListener(processListener);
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
        output.setLength(0);
    }
}
