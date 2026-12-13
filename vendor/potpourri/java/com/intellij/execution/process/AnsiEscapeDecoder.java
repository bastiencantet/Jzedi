package com.intellij.execution.process;

import com.intellij.openapi.util.Key;

public final class AnsiEscapeDecoder {
    public interface ColoredTextAcceptor { void coloredTextAvailable(String text, Key<?> attributes); }
    private static final java.util.regex.Pattern CSI =
            java.util.regex.Pattern.compile("\\x1B\\[[0-?]*[ -/]*[@-~]");
    private static final java.util.regex.Pattern INCOMPLETE_CSI =
            java.util.regex.Pattern.compile("\\x1B(?:\\[[0-?]{0,64}[ -/]{0,16})?\\z");

    private static final class Stream {
        String pending = "";
    }

    private final Stream stdout = new Stream();
    private final Stream stderr = new Stream();

    public synchronized void escapeText(String text, Key<?> attributes, ColoredTextAcceptor acceptor) {
        var stream = ProcessOutputType.isStdout(attributes) ? stdout
                : ProcessOutputType.isStderr(attributes) ? stderr : null;
        if (stream != null && !stream.pending.isEmpty()) text = stream.pending + text;
        if (text.indexOf('\u001b') < 0) {
            if (!text.isEmpty()) acceptor.coloredTextAvailable(text, attributes);
            return;
        }
        if (stream != null) {
            // Emit ordinary text immediately and retain only a bounded control-sequence suffix.
            var incomplete = INCOMPLETE_CSI.matcher(text);
            if (incomplete.find()) {
                stream.pending = incomplete.group();
                text = text.substring(0, incomplete.start());
            } else {
                stream.pending = "";
            }
        }
        String visible = CSI.matcher(text).replaceAll("");
        if (!visible.isEmpty()) acceptor.coloredTextAvailable(visible, attributes);
    }

    synchronized void clearPending() {
        stdout.pending = "";
        stderr.pending = "";
    }
}
