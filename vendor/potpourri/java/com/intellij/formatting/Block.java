package com.intellij.formatting;

import com.intellij.openapi.util.TextRange;
import java.util.List;

public interface Block {
    TextRange getTextRange();
    List<Block> getSubBlocks();
    Wrap getWrap();
    Indent getIndent();
    Alignment getAlignment();
    Spacing getSpacing(Block left, Block right);
    ChildAttributes getChildAttributes(int index);
    boolean isIncomplete();
    boolean isLeaf();
    default String getDebugName() { return getClass().getSimpleName(); }
}
