package com.intellij.diff.contents;

import com.intellij.diff.util.LineCol;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.Navigatable;
import com.intellij.util.LineSeparator;
import java.nio.charset.Charset;

public interface DocumentContent extends DiffContent {
    Document getDocument();
    default VirtualFile getHighlightFile() { return null; }
    default Navigatable getNavigatable(LineCol position) { return null; }
    default LineSeparator getLineSeparator() { return null; }
    default Charset getCharset() { return null; }
    default Boolean hasBom() { return null; }
    default OpenFileDescriptor getOpenFileDescriptor(int offset) {
        return getNavigatable(LineCol.fromOffset(getDocument(), offset)) instanceof OpenFileDescriptor descriptor
                ? descriptor : null;
    }
}
