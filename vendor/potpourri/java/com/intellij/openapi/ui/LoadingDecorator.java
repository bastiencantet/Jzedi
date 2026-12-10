package com.intellij.openapi.ui;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.util.ui.AnimatedIcon;
import com.intellij.util.ui.AsyncProcessIcon;
import java.awt.CardLayout;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import kotlin.jvm.internal.DefaultConstructorMarker;

public class LoadingDecorator implements Disposable {
    private static final String CONTENT = "content";
    private static final String STATUS = "status";
    private final CardLayout cards = new CardLayout();
    private final JPanel component = new JPanel(cards);
    private final JLabel text = new JLabel("Loading…");
    private final AnimatedIcon icon;
    private final Timer delay;
    private boolean loading;
    private boolean disposed;

    public LoadingDecorator(JComponent content, Disposable parent, int delayMillis,
                            boolean useMinimumSize, AnimatedIcon icon) {
        this.icon = icon == null ? new AsyncProcessIcon("Loading") : icon;
        var status = new JPanel();
        status.setLayout(new BoxLayout(status, BoxLayout.Y_AXIS));
        status.add(this.icon);
        status.add(text);
        component.add(content, CONTENT);
        component.add(status, STATUS);
        if (useMinimumSize) component.setMinimumSize(content.getMinimumSize());
        this.icon.suspend();
        delay = new Timer(Math.max(0, delayMillis), event -> showStatus());
        delay.setRepeats(false);
        Disposer.register(parent, this);
    }

    public LoadingDecorator(JComponent content, Disposable parent, int delay, boolean minimum,
                            AnimatedIcon icon, int mask, DefaultConstructorMarker marker) {
        this(content, parent, delay, (mask & 8) == 0 && minimum, (mask & 16) == 0 ? icon : null);
    }

    public LoadingDecorator(JComponent content, Disposable parent, int delay, boolean minimum,
                            AsyncProcessIcon icon, int mask, DefaultConstructorMarker marker) {
        this(content, parent, delay, minimum, (AnimatedIcon) icon, mask, marker);
    }

    public JComponent getComponent() { return component; }
    public boolean isLoading() { return loading; }
    public void setLoadingText(String value) { text.setText(value); }

    public void startLoading(boolean takeSnapshot) {
        if (disposed || loading) return;
        loading = true;
        if (delay.getInitialDelay() == 0) showStatus();
        else delay.start();
    }

    private void showStatus() {
        if (!loading) return;
        cards.show(component, STATUS);
        icon.resume();
    }

    public void stopLoading() {
        loading = false;
        delay.stop();
        icon.suspend();
        cards.show(component, CONTENT);
    }

    @Override public void dispose() {
        disposed = true;
        stopLoading();
        icon.dispose();
    }
}
