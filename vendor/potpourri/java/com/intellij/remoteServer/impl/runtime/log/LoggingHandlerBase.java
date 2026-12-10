package com.intellij.remoteServer.impl.runtime.log;

import com.intellij.openapi.ui.ComponentContainer;
import javax.swing.JComponent;

public abstract class LoggingHandlerBase implements ComponentContainer {
    private final String name;

    public LoggingHandlerBase(String name) { this.name = name; }

    public String getPresentableName() { return name; }
    @Override public JComponent getPreferredFocusableComponent() { return getComponent(); }
    public abstract boolean isClosed();
    public abstract void close();
    @Override public void dispose() { close(); }
}
