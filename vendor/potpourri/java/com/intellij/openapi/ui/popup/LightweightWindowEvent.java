package com.intellij.openapi.ui.popup;

import java.util.Objects;

public class LightweightWindowEvent {
    private final LightweightWindow window;
    private final boolean ok;

    public LightweightWindowEvent(LightweightWindow window) { this(window, false); }
    public LightweightWindowEvent(LightweightWindow window, boolean ok) {
        this.window = Objects.requireNonNull(window);
        this.ok = ok;
    }

    public boolean isOk() { return ok; }
    public Balloon asBalloon() { return (Balloon) window; }
    public JBPopup asPopup() { return (JBPopup) window; }
}
