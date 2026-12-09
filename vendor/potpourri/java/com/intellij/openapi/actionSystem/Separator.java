package com.intellij.openapi.actionSystem;

import com.intellij.openapi.project.DumbAware;

public class Separator extends AnAction implements DumbAware {
    private static final Separator INSTANCE = new Separator();
    public Separator() {}
    public Separator(String text) { super(text); }
    public static Separator getInstance() { return INSTANCE; }
    public static Separator create() { return INSTANCE; }
    public static Separator create(String text) { return text == null ? INSTANCE : new Separator(text); }
    public String getText() { return getTemplatePresentation().getText(); }
    @Override public void actionPerformed(AnActionEvent event) {
        throw new UnsupportedOperationException("A separator is not an executable action");
    }
}
