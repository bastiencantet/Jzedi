package com.intellij.openapi.actionSystem;

public abstract class AnAction {
    private boolean injectedContext;
    public void setInjectedContext(boolean value) { injectedContext = value; }
    public boolean isInInjectedContext() { return injectedContext; }
    public static final AnAction[] EMPTY_ARRAY = new AnAction[0];
    private final Presentation presentation = new Presentation();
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
