package com.intellij.openapi.diagnostic;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/** In-memory diagnostic payload. The bridge does not publish or log its contents. */
public final class Attachment {
    public static final Attachment[] EMPTY_ARRAY = {};
    private static final int MAX_BYTES = 1024 * 1024;
    private final String path;
    private final byte[] bytes;
    private final String displayText;
    private boolean included;

    public Attachment(String path, String content) {
        this(path, content.substring(0, Math.min(MAX_BYTES, content.length())).getBytes(StandardCharsets.UTF_8), content);
    }

    public Attachment(String path, byte[] bytes, String displayText) {
        this.path = Objects.requireNonNull(path);
        this.bytes = java.util.Arrays.copyOf(bytes, Math.min(MAX_BYTES, bytes.length));
        this.displayText = displayText.substring(0, Math.min(MAX_BYTES, displayText.length()));
    }

    public String getPath() { return path; }
    public String getName() { return path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1); }
    public String getDisplayText() { return displayText; }
    public byte[] getBytes() { return bytes.clone(); }
    public String getEncodedBytes() { return Base64.getEncoder().encodeToString(bytes); }
    public InputStream openContentStream() { return new ByteArrayInputStream(bytes); }
    public boolean isIncluded() { return included; }
    public void setIncluded(boolean included) { this.included = included; }
    @Override public String toString() { return path; }
}
