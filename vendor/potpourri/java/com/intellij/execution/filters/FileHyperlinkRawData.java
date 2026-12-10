package com.intellij.execution.filters;

public record FileHyperlinkRawData(String getFilePath, int getDocumentLine, int getDocumentColumn,
                                   int getHyperlinkStartInd, int getHyperlinkEndInd, boolean getIsUseBrowser) {
    public FileHyperlinkRawData(String path, int line, int column, int start, int end) {
        this(path, line, column, start, end, false);
    }
}
