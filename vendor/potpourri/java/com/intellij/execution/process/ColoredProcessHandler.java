package com.intellij.execution.process;

import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.openapi.util.Key;

public class ColoredProcessHandler extends OSProcessHandler implements AnsiEscapeDecoder.ColoredTextAcceptor {
    private final AnsiEscapeDecoder decoder = new AnsiEscapeDecoder();

    public ColoredProcessHandler(GeneralCommandLine line) throws ProcessNotCreatedException { super(line); }

    public ColoredProcessHandler(Process process, String commandLine, java.nio.charset.Charset charset) {
        super(process, commandLine, charset);
    }

    @Override public synchronized void notifyTextAvailable(String text, Key<?> type) {
        if (isProcessTerminated()) {
            super.notifyTextAvailable(text, type);
            return;
        }
        decoder.escapeText(text, type, this);
    }

    @Override public void coloredTextAvailable(String text, Key<?> type) {
        if (!text.isEmpty()) super.notifyTextAvailable(text, type);
    }

    @Override protected synchronized void finish(int code) {
        decoder.clearPending();
        super.finish(code);
    }
}
