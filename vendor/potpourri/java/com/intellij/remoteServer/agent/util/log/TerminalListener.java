package com.intellij.remoteServer.agent.util.log;

public interface TerminalListener {
    @FunctionalInterface
    interface TtyResizeHandler {
        void onTtyResizeRequest(int columns, int rows);
    }
}
