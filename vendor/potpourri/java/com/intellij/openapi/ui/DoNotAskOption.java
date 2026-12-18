package com.intellij.openapi.ui;

public interface DoNotAskOption {
    boolean isToBeShown();
    void setToBeShown(boolean value, int exitCode);
    boolean canBeHidden();
    boolean shouldSaveOptionsOnCancel();
    String getDoNotShowMessage();

    abstract class Adapter implements DoNotAskOption {
        public abstract void rememberChoice(boolean selected, int exitCode);
        public boolean isSelectedByDefault() { return false; }
        @Override public boolean shouldSaveOptionsOnCancel() { return false; }
        @Override public String getDoNotShowMessage() { return "Do not show again"; }
        @Override public final boolean isToBeShown() { return !isSelectedByDefault(); }
        @Override public final void setToBeShown(boolean value, int exitCode) { rememberChoice(!value, exitCode); }
        @Override public final boolean canBeHidden() { return true; }
    }
}
