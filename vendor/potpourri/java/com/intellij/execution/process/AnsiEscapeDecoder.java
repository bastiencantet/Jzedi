package com.intellij.execution.process;

import com.intellij.openapi.util.Key;

public final class AnsiEscapeDecoder {
    public interface ColoredTextAcceptor { void coloredTextAvailable(String text, Key<?> attributes); }
    private static final java.util.regex.Pattern CSI = java.util.regex.Pattern.compile("\\x1B\\[[0-?]*[ -/]*[@-~]");
    public void escapeText(String text, Key<?> attributes, ColoredTextAcceptor acceptor) {
        acceptor.coloredTextAvailable(CSI.matcher(text).replaceAll(""), attributes);
    }
}
