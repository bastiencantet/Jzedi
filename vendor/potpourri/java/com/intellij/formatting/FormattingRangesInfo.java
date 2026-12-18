package com.intellij.formatting;

import com.intellij.openapi.util.TextRange;
import java.util.List;

public interface FormattingRangesInfo {
    boolean isWhitespaceReadOnly(TextRange range);
    boolean isReadOnly(TextRange range);
    boolean isOnInsertedLine(int offset);
    List<TextRange> getTextRanges();
    TextRange getBoundRange();
}
