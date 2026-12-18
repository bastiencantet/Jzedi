package com.intellij.execution.process;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.text.StringUtil;
import java.util.List;

public class ProcessOutput {
    private final StringBuilder stdout = new StringBuilder();
    private final StringBuilder stderr = new StringBuilder();
    private volatile Integer exitCode;
    private volatile boolean timeout;
    private volatile boolean cancelled;

    public ProcessOutput() {}
    public ProcessOutput(int exitCode) { this.exitCode = exitCode; }
    public ProcessOutput(String out, String err, int exitCode, boolean timeout, boolean cancelled) {
        this(exitCode);
        stdout.append(out);
        stderr.append(err);
        this.timeout = timeout;
        this.cancelled = cancelled;
    }

    private static void append(StringBuilder stream, String text) {
        if (text.indexOf('\b') < 0) {
            stream.append(text);
            return;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '\b') stream.append(c);
            else if (!stream.isEmpty()) stream.setLength(stream.length() - 1);
        }
    }

    public synchronized void appendStdout(String text) { append(stdout, text); }
    public synchronized void appendStderr(String text) { append(stderr, text); }
    public synchronized String getStdout() { return stdout.toString(); }
    public synchronized String getStderr() { return stderr.toString(); }
    public List<String> getStdoutLines() { return getStdoutLines(true); }
    public List<String> getStderrLines() { return getStderrLines(true); }
    public List<String> getStdoutLines(boolean excludeEmpty) {
        return StringUtil.split(StringUtil.convertLineSeparators(getStdout()), "\n", true, excludeEmpty);
    }
    public List<String> getStderrLines(boolean excludeEmpty) {
        return StringUtil.split(StringUtil.convertLineSeparators(getStderr()), "\n", true, excludeEmpty);
    }
    public boolean checkSuccess(Logger logger) {
        if (getExitCode() == 0 && !isTimeout()) return true;
        logger.info(isTimeout() ? "Timed out" : "Exit code " + getExitCode() + ": " + getStderr());
        return false;
    }
    public void setExitCode(int value) { exitCode = value; }
    public int getExitCode() { Integer code = exitCode; return code == null ? -1 : code; }
    public boolean isExitCodeSet() { return exitCode != null; }
    public void setTimeout() { timeout = true; }
    public boolean isTimeout() { return timeout; }
    public void setCancelled() { cancelled = true; }
    public boolean isCancelled() { return cancelled; }
    @Override public String toString() {
        return "ProcessOutput{exitCode=" + exitCode + ", timeout=" + timeout + ", cancelled=" + cancelled
                + ", stdout=" + getStdout() + ", stderr=" + getStderr() + "}";
    }
}
