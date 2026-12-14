package com.intellij.openapi.progress;

import java.util.Objects;

public class EmptyProgressIndicator implements ProgressIndicator {
    private volatile boolean running, canceled, indeterminate = true;
    private volatile String text = "", detail = "";
    private volatile double fraction;
    private final Runnable changed = potpourri.WindowPool.uiChangeNotifier();

    public static ProgressIndicator notNullize(ProgressIndicator indicator) {
        return indicator != null ? indicator : new EmptyProgressIndicator();
    }

    @Override public void start() { running = true; changed.run(); }
    @Override public void stop() { running = false; changed.run(); }
    @Override public boolean isRunning() { return running; }
    @Override public void cancel() { canceled = true; changed.run(); }
    @Override public boolean isCanceled() { return canceled || Thread.currentThread().isInterrupted(); }
    @Override public String getText() { return text; }
    @Override public String getText2() { return detail; }
    @Override public void setText(String value) { text = Objects.requireNonNullElse(value, ""); changed.run(); }
    @Override public void setText2(String value) { detail = Objects.requireNonNullElse(value, ""); changed.run(); }
    @Override public double getFraction() { return fraction; }
    @Override public void setFraction(double value) {
        if (Double.isFinite(value)) {
            fraction = Math.max(0.0, Math.min(1.0, value));
            changed.run();
        }
    }
    @Override public boolean isIndeterminate() { return indeterminate; }
    @Override public void setIndeterminate(boolean value) { indeterminate = value; changed.run(); }
}
