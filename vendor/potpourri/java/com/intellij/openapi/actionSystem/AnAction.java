package com.intellij.openapi.actionSystem;

public abstract class AnAction {
    public static final com.intellij.openapi.util.Key<java.util.List<AnAction>> ACTIONS_KEY =
            com.intellij.openapi.util.Key.create("AnAction.shortcutSet");
    private boolean injectedContext;
    public void setInjectedContext(boolean value) { injectedContext = value; }
    public boolean isInInjectedContext() { return injectedContext; }
    public static final AnAction[] EMPTY_ARRAY = new AnAction[0];
    private volatile Presentation presentation;
    private ShortcutSet shortcuts = CustomShortcutSet.EMPTY;
    public ShortcutSet getShortcutSet() { return shortcuts; }
    public void setShortcutSet(ShortcutSet value) { shortcuts = java.util.Objects.requireNonNull(value); }
    void setDescriptorShortcutSet(ShortcutSet value) { shortcuts = value; }
    public void copyShortcutFrom(AnAction action) { shortcuts = action.getShortcutSet(); }
    public void registerCustomShortcutSet(ShortcutSet value, javax.swing.JComponent component) {
        registerCustomShortcutSet(value, component, null);
    }
    public void registerCustomShortcutSet(int keyCode, int modifiers, javax.swing.JComponent component) {
        var shortcut = new KeyboardShortcut(javax.swing.KeyStroke.getKeyStroke(keyCode, modifiers), null);
        registerCustomShortcutSet(() -> new Shortcut[] { shortcut }, component, null);
    }
    public void registerCustomShortcutSet(ShortcutSet value, javax.swing.JComponent component,
                                          com.intellij.openapi.Disposable parent) {
        setShortcutSet(value);
        registerCustomShortcutSet(component, parent);
    }
    public void registerCustomShortcutSet(javax.swing.JComponent component, com.intellij.openapi.Disposable parent) {
        if (component == null) return;
        ComponentShortcuts.register(component, this, getShortcutSet(), parent);
    }

    public void unregisterCustomShortcutSet(javax.swing.JComponent component) {
        if (component != null) ComponentShortcuts.remove(component, this);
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
    public AnAction() {}
    public static com.intellij.openapi.project.Project getEventProject(AnActionEvent event) { return event.getProject(); }
    public AnAction(java.util.function.Supplier<String> text) { getTemplatePresentation().setText(text); }
    public AnAction(java.util.function.Supplier<String> text, javax.swing.Icon icon) {
        var template = getTemplatePresentation();
        template.setText(text);
        template.setIcon(icon);
    }
    public AnAction(String text) { getTemplatePresentation().setText(text); }
    public AnAction(javax.swing.Icon icon) { getTemplatePresentation().setIcon(icon); }
    public AnAction(String text, String description, javax.swing.Icon icon) {
        var template = getTemplatePresentation();
        template.setText(text);
        template.setDescription(description);
        template.setIcon(icon);
    }
    public AnAction(java.util.function.Supplier<String> text, java.util.function.Supplier<String> description) {
        this(text, description, (javax.swing.Icon) null);
    }

    public AnAction(java.util.function.Supplier<String> text, java.util.function.Supplier<String> description,
                    javax.swing.Icon icon) {
        this(text, description, () -> icon);
    }

    public AnAction(java.util.function.Supplier<String> text, java.util.function.Supplier<String> description,
                    java.util.function.Supplier<? extends javax.swing.Icon> icon) {
        var template = getTemplatePresentation();
        template.setText(text);
        template.setDescription(description);
        template.setIconSupplier(icon);
    }

    public String getTemplateText() { return getTemplatePresentation().getText(); }

    public void update(AnActionEvent event) {}
    public abstract void actionPerformed(AnActionEvent event);
}
