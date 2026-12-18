package com.intellij.diff;

import com.intellij.diff.contents.DiffContentBase;
import com.intellij.diff.contents.FileContent;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.vfs.VirtualFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class FileSnapshot extends DiffContentBase implements FileContent {
    static final int MAX_BYTES = 64 * 1024;
    private final VirtualFile file;
    private final String text;

    FileSnapshot(VirtualFile file) throws IOException {
        this.file = file;
        try (var input = file.getInputStream()) {
            var bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IOException("Comparison file exceeds 64 KiB");
            text = new String(bytes, file.getCharset());
            if (text.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES)
                throw new IOException("Comparison text exceeds 64 KiB");
        }
    }

    @Override public FileType getContentType() { return file.getFileType(); }
    @Override public VirtualFile getFile() { return file; }
    String getText() { return text; }
}
