package com.intellij.openapi.editor;

import com.intellij.openapi.editor.event.CaretListener;
import java.util.List;

public interface CaretModel {
    default void addCaretListener(CaretListener listener) {
        throw new UnsupportedOperationException("This caret model does not publish movement");
    }
    default void removeCaretListener(CaretListener listener) {
        throw new UnsupportedOperationException("This caret model does not publish movement");
    }
    default void addCaretListener(CaretListener listener, com.intellij.openapi.Disposable parent) {
        addCaretListener(listener);
        try {
            com.intellij.openapi.util.Disposer.register(parent, () -> removeCaretListener(listener));
        } catch (RuntimeException failure) {
            removeCaretListener(listener);
            throw failure;
        }
    }
    Caret getPrimaryCaret();
    default Caret getCurrentCaret() { return getPrimaryCaret(); }
    default int getOffset() { return getCurrentCaret().getOffset(); }
    List<Caret> getAllCarets();
    default void moveToOffset(int offset) { getCurrentCaret().moveToOffset(offset); }
    default void moveToLogicalPosition(LogicalPosition position) { getCurrentCaret().moveToLogicalPosition(position); }
    default void moveToVisualPosition(VisualPosition position) { getCurrentCaret().moveToVisualPosition(position); }
    default LogicalPosition getLogicalPosition() { return getCurrentCaret().getLogicalPosition(); }
    default int getMaxCaretCount() { return 4096; }
    default VisualPosition getVisualPosition() { return getCurrentCaret().getVisualPosition(); }
    default Caret getCaretAt(VisualPosition position) {
        for (var caret : getAllCarets()) if (caret.getVisualPosition().equals(position)) return caret;
        return null;
    }
    boolean removeCaret(Caret caret);
    default void setCaretsAndSelections(List<? extends CaretState> states) { setCaretsAndSelections(states, true); }
    void setCaretsAndSelections(List<? extends CaretState> states, boolean updateSystemSelection);
    default List<CaretState> getCaretsAndSelections() {
        return new java.util.ArrayList<>(getAllCarets().stream().map(c -> new CaretState(c.getLogicalPosition(),
            c.getEditor().offsetToLogicalPosition(c.getSelectionStart()),
            c.getEditor().offsetToLogicalPosition(c.getSelectionEnd()))).toList());
    }
    default void runForEachCaret(CaretAction action) { runForEachCaret(action, false); }
    void runForEachCaret(CaretAction action, boolean reverse);
    default int getCaretCount() { return getAllCarets().size(); }
    default boolean supportsMultipleCarets() { return true; }
}
