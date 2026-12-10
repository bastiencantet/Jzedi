package com.intellij.execution.process;

public final class ProcessEvent extends java.util.EventObject {
    private final String text;
    private final int code;
    public ProcessEvent(ProcessHandler handler) { this(handler, null, 0); }
    public ProcessEvent(ProcessHandler handler, String text) { this(handler, text, 0); }
    public ProcessEvent(ProcessHandler handler, int code) { this(handler, null, code); }
    private ProcessEvent(ProcessHandler handler, String text, int code) {
        super(handler);
        this.text = text;
        this.code = code;
    }
    public ProcessHandler getProcessHandler() { return (ProcessHandler) getSource(); }
    public String getText() { return text; }
    public int getExitCode() { return code; }
}
