package com.intellij.util.ui;

import com.intellij.openapi.Disposable;
import java.awt.BorderLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;

public class AsyncProcessIcon extends JPanel implements Disposable {
    private final JProgressBar progress = new JProgressBar();
    private boolean disposed;

    public AsyncProcessIcon(String name) {
        super(new BorderLayout());
        setName(name);
        setOpaque(false);
        progress.getAccessibleContext().setAccessibleName(name);
        progress.setPreferredSize(new java.awt.Dimension(24, 10));
        if (java.awt.GraphicsEnvironment.isHeadless()) add(new JLabel("Working…"));
        else add(progress);
    }

    @Override public void setVisible(boolean visible) {
        super.setVisible(visible);
        if (progress != null) progress.setIndeterminate(visible && !disposed && isShowing());
    }

    @Override public void addNotify() {
        super.addNotify();
        progress.setIndeterminate(isVisible() && !disposed);
    }

    @Override public void removeNotify() {
        progress.setIndeterminate(false);
        super.removeNotify();
    }

    public void resume() { if (!disposed) setVisible(true); }
    public void suspend() { setVisible(false); }
    public boolean isDisposed() { return disposed; }
    public void dispose() { disposed = true; suspend(); }
}
