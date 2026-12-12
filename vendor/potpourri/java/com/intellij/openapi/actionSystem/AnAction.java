package com.intellij.openapi.actionSystem;

public abstract class AnAction {
    private boolean injectedContext;
    public void setInjectedContext(boolean value) { injectedContext = value; }
    public boolean isInInjectedContext() { return injectedContext; }
    public static final AnAction[] EMPTY_ARRAY = new AnAction[0];
    private volatile Presentation presentation;
    private ShortcutSet shortcuts = () -> new Shortcut[0];
    public ShortcutSet getShortcutSet() { return shortcuts; }
    void setDescriptorShortcutSet(ShortcutSet value) { shortcuts = value; }
    public void copyShortcutFrom(AnAction action) { shortcuts = action.getShortcutSet(); }
    public void registerCustomShortcutSet(ShortcutSet value, javax.swing.JComponent component) {
        shortcuts = java.util.Objects.requireNonNull(value);
        ComponentShortcuts.register(component, this, value);
    }
    public void registerCustomShortcutSet(ShortcutSet value, javax.swing.JComponent component,
                                          com.intellij.openapi.Disposable parent) {
        var unregister = ComponentShortcuts.register(component, this, java.util.Objects.requireNonNull(value));
        Runnable release = () -> {
            if (javax.swing.SwingUtilities.isEventDispatchThread()) unregister.run();
            else com.intellij.util.concurrency.EdtExecutorService.getInstance().execute(unregister);
        };
        if (parent != null && !com.intellij.openapi.util.Disposer.tryRegister(parent, release::run)) release.run();
    }

    public void unregisterCustomShortcutSet(javax.swing.JComponent component) {
        ComponentShortcuts.remove(component, this);
    }

    public Presentation getTemplatePresentation() {
        var current = presentation;
        if (current != null) return current;
        synchronized (this) {
            if (presentation == null) presentation = createTemplatePresentation();
            return presentation;
        }
    }

    public Presentation createTemplatePresentation() { return new Presentation(); }
    public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
    protected AnAction() {}
    protected static com.intellij.openapi.project.Project getEventProject(AnActionEvent event) { return event.getProject(); }
    protected AnAction(java.util.function.Supplier<String> text) { getTemplatePresentation().setText(text); }
    protected AnAction(java.util.function.Supplier<String> text, javax.swing.Icon icon) {
        var template = getTemplatePresentation();
        template.setText(text);
        template.setIcon(icon);
    }
    protected AnAction(String text) { getTemplatePresentation().setText(text); }
    protected AnAction(javax.swing.Icon icon) { getTemplatePresentation().setIcon(icon); }
    protected AnAction(String text, String description, javax.swing.Icon icon) {
        var template = getTemplatePresentation();
        template.setText(text);
        template.setDescription(description);
        template.setIcon(icon);
    }
    public void update(AnActionEvent event) {}
    public abstract void actionPerformed(AnActionEvent event);
}
