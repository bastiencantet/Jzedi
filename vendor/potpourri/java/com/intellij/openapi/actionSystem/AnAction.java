package com.intellij.openapi.actionSystem;

public abstract class AnAction {
    private boolean injectedContext;
    public void setInjectedContext(boolean value) { injectedContext = value; }
    public boolean isInInjectedContext() { return injectedContext; }
    public static final AnAction[] EMPTY_ARRAY = new AnAction[0];
    private final Presentation presentation = new Presentation();
    private ShortcutSet shortcuts = () -> new Shortcut[0];
    public ShortcutSet getShortcutSet() { return shortcuts; }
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

    public Presentation getTemplatePresentation() { return presentation; }
    public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
    protected AnAction() {}
    protected static com.intellij.openapi.project.Project getEventProject(AnActionEvent event) { return event.getProject(); }
    protected AnAction(java.util.function.Supplier<String> text) { presentation.setText(text); }
    protected AnAction(java.util.function.Supplier<String> text, javax.swing.Icon icon) {
        this(text);
        presentation.setIcon(icon);
    }
    protected AnAction(String text) { presentation.setText(text); }
    protected AnAction(javax.swing.Icon icon) { presentation.setIcon(icon); }
    protected AnAction(String text, String description, javax.swing.Icon icon) {
        this(text);
        presentation.setDescription(description);
        presentation.setIcon(icon);
    }
    public void update(AnActionEvent event) {}
    public abstract void actionPerformed(AnActionEvent event);
}
