package com.intellij.execution.filters;

import com.intellij.openapi.editor.Document;
import com.intellij.util.Consumer;

public interface FilterMixin {
    boolean shouldRunHeavy();
    void applyHeavyFilter(Document document, int startOffset, int startLine, Consumer<? super AdditionalHighlight> result);
    String getUpdateMessage();

    abstract class AdditionalHighlight extends Filter.ResultItem {
        protected AdditionalHighlight(int start, int end) { super(start, end, null, null); }
    }
}
