package com.intellij.execution.process;

import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.openapi.util.Key;
import java.util.IdentityHashMap;
import java.util.regex.Pattern;

public class ColoredProcessHandler extends OSProcessHandler implements AnsiEscapeDecoder.ColoredTextAcceptor {
    private static final Pattern INCOMPLETE_CSI = Pattern.compile("\\x1B(?:\\[[0-?]{0,64}[ -/]{0,16})?\\z");
    private final AnsiEscapeDecoder decoder = new AnsiEscapeDecoder();
    private final IdentityHashMap<Key<?>, String> pending = new IdentityHashMap<>();

    public ColoredProcessHandler(GeneralCommandLine line) throws ProcessNotCreatedException { super(line); }

    @Override public synchronized void notifyTextAvailable(String text, Key<?> type) {
        if (isProcessTerminated()) return;
        String remainder = pending.remove(type);
        String data = remainder == null ? text : remainder + text;
        var incomplete = INCOMPLETE_CSI.matcher(data);
        if (incomplete.find()) {
            pending.put(type, incomplete.group());
            data = data.substring(0, incomplete.start());
        }
        decoder.escapeText(data, type, this);
    }

    @Override public void coloredTextAvailable(String text, Key<?> type) {
        if (!text.isEmpty()) super.notifyTextAvailable(text, type);
    }

    @Override protected synchronized void finish(int code) {
        pending.clear();
        super.finish(code);
    }
}
