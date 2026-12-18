package com.intellij.openapi.editor.actionSystem;

import com.intellij.util.text.ImmutableCharSequence;

public interface ActionPlan {
    ImmutableCharSequence getText();
    void replace(int begin, int end, String text);
    int getCaretOffset();
    void setCaretOffset(int offset);
}
