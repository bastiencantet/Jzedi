package com.intellij.openapi.editor;

import java.util.List;

public interface CaretModel {
    Caret getPrimaryCaret();
    default Caret getCurrentCaret() { return getPrimaryCaret(); }
    default int getOffset() { return getCurrentCaret().getOffset(); }
    List<Caret> getAllCarets();
    default void moveToOffset(int offset) { getCurrentCaret().moveToOffset(offset); }
    default LogicalPosition getLogicalPosition() { return getCurrentCaret().getLogicalPosition(); }
    default List<CaretState> getCaretsAndSelections() {
        return getAllCarets().stream().map(c -> new CaretState(c.getLogicalPosition(),
            c.getEditor().offsetToLogicalPosition(c.getSelectionStart()),
            c.getEditor().offsetToLogicalPosition(c.getSelectionEnd()))).toList();
    }
    default void runForEachCaret(CaretAction action) { runForEachCaret(action, false); }
    void runForEachCaret(CaretAction action, boolean reverse);
    default int getCaretCount() { return getAllCarets().size(); }
    default boolean supportsMultipleCarets() { return true; }
}
