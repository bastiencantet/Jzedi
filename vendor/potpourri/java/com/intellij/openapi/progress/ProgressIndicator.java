package com.intellij.openapi.progress;

public interface ProgressIndicator {
    void start();
    void stop();
    boolean isRunning();
    void cancel();
    boolean isCanceled();
    default void checkCanceled() {
        if (isCanceled()) throw new ProcessCanceledException();
    }
    void setText(String text);
    String getText();
    void setText2(String text);
    String getText2();
    void setFraction(double fraction);
    double getFraction();
    void setIndeterminate(boolean indeterminate);
    boolean isIndeterminate();
}
