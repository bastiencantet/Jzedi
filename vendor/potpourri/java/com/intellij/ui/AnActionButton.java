package com.intellij.ui;

import com.intellij.ide.DataManager;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.util.Disposer;
import java.util.*;
import java.util.function.Supplier;
import javax.swing.Icon;
import javax.swing.JComponent;

public abstract class AnActionButton extends AnAction {
    private final Set<AnActionButtonUpdater> checks = new LinkedHashSet<>();
    private final List<ActionButtonListener> listeners = new ArrayList<>();
    private JComponent target;
    private boolean enabled = true, visible = true;

    public AnActionButton() {}
    public AnActionButton(String text) { super(text); }
    public AnActionButton(Supplier<String> text) { super(text); }
    public AnActionButton(String text, Icon icon) { super(text, null, icon); }
    public AnActionButton(Supplier<String> text, Icon icon) {
        super(text);
        getTemplatePresentation().setIcon(icon);
    }
    public AnActionButton(String text, String description, Icon icon) { super(text, description, icon); }

    public JComponent getContextComponent() { return target; }
    public void setContextComponent(JComponent component) { target = component; }
    public DataContext getDataContext() { return DataManager.getInstance().getDataContext(target); }
    public boolean isEnabled() { return enabled; }
    public boolean isVisible() { return visible; }
    public void setEnabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        for (var listener : List.copyOf(listeners)) listener.isEnabledChanged(value);
    }
    public void setVisible(boolean value) {
        if (visible == value) return;
        visible = value;
        for (var listener : List.copyOf(listeners)) listener.isVisibleChanged(value);
    }
    public interface ActionButtonListener {
        default void isEnabledChanged(boolean value) {}
        default void isVisibleChanged(boolean value) {}
    }
    public void addActionButtonListener(ActionButtonListener listener, Disposable parent) {
        Disposer.register(parent, () -> listeners.remove(listener));
        listeners.add(listener);
    }
    public boolean removeActionButtonListener(ActionButtonListener listener) { return listeners.remove(listener); }
    public final void addCustomUpdater(AnActionButtonUpdater check) { checks.add(Objects.requireNonNull(check)); }
    @Override public final void update(AnActionEvent event) {
        boolean allowed = isEnabled() && checks.stream().allMatch(check -> check.isEnabled(event));
        var state = event.getPresentation();
        state.setVisible(isVisible());
        state.setEnabled(allowed);
        if (allowed) updateButton(event);
    }
    public void updateButton(AnActionEvent event) {}
}
