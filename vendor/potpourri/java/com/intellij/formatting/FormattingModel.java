package com.intellij.formatting;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;

public interface FormattingModel {
    Block getRootBlock();
    FormattingDocumentModel getDocumentModel();
    TextRange replaceWhiteSpace(TextRange range, String text);
    TextRange shiftIndentInsideRange(ASTNode node, TextRange range, int shift);
    void commitChanges();
}
