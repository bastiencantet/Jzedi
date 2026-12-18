package com.intellij.injected.editor;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.Segment;
import com.intellij.openapi.util.TextRange;
import com.intellij.util.text.StringOperation;
import java.util.Collection;

public interface DocumentWindow extends Document {
    Document getDelegate();
    int injectedToHost(int offset);
    TextRange injectedToHost(TextRange range);
    int hostToInjected(int offset);
    TextRange getHostRange(int offset);
    int injectedToHostLine(int line);
    Segment[] getHostRanges();
    boolean areRangesEqual(DocumentWindow other);
    boolean isValid();
    boolean containsRange(int start, int end);
    boolean isOneLine();
    Collection<StringOperation> prepareReplaceString(int start, int end, CharSequence content);
}
