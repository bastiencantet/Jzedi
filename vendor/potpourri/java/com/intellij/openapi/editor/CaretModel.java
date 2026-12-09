package com.intellij.openapi.editor;

import java.util.List;

public interface CaretModel {
    Caret getPrimaryCaret();
    default Caret getCurrentCaret() { return getPrimaryCaret(); }
    default int getOffset() { return getCurrentCaret().getOffset(); }
    List<Caret> getAllCarets();
    default void runForEachCaret(CaretAction action) { runForEachCaret(action, false); }
    void runForEachCaret(CaretAction action, boolean reverse);
    default int getCaretCount() { return getAllCarets().size(); }
    default boolean supportsMultipleCarets() { return true; }
}
