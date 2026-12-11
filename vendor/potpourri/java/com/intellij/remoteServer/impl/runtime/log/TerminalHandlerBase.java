package com.intellij.remoteServer.impl.runtime.log;

import com.intellij.remoteServer.agent.util.log.TerminalListener.TtyResizeHandler;
import com.intellij.remoteServer.runtime.log.TerminalHandler;
import java.util.Objects;

public abstract class TerminalHandlerBase extends LoggingHandlerBase implements TerminalHandler {
    private volatile TtyResizeHandler resizeHandler = (columns, rows) -> {};

    public TerminalHandlerBase(String name) { super(name); }

    public void setResizeHandler(TtyResizeHandler handler) { resizeHandler = Objects.requireNonNull(handler); }

    protected TtyResizeHandler getResizeHandler() { return resizeHandler; }

    protected void resize(int columns, int rows) {
        if (!isClosed()) getResizeHandler().onTtyResizeRequest(columns, rows);
    }
}
