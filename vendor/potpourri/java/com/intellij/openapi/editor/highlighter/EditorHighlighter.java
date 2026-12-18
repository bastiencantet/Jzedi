package com.intellij.openapi.editor.highlighter;

import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.event.DocumentListener;
import java.util.Objects;

public interface EditorHighlighter extends DocumentListener {
    HighlighterIterator createIterator(int startOffset);
    default void setText(CharSequence text) { Objects.requireNonNull(text); }
    void setEditor(HighlighterClient client);
    default void setColorScheme(EditorColorsScheme scheme) { Objects.requireNonNull(scheme); }
}
