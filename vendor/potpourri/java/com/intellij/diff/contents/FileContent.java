package com.intellij.diff.contents;

import com.intellij.openapi.vfs.VirtualFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class FileContent extends DiffContent {
    private static final int MAX_BYTES = 64 * 1024;
    private final VirtualFile file;
    private final String text;

    public FileContent(VirtualFile file) throws IOException {
        this.file = file;
        try (var input = file.getInputStream()) {
            var bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IOException("Comparison file exceeds 64 KiB");
            text = new String(bytes, file.getCharset());
            if (text.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES)
                throw new IOException("Comparison text exceeds 64 KiB");
        }
    }

    public VirtualFile getFile() { return file; }
    public String getText() { return text; }
}
