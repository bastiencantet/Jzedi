package com.intellij.openapi.editor;

import java.util.stream.Collectors;

public interface SelectionModel {
    Editor getEditor();
    private Caret current() { return getEditor().getCaretModel().getCurrentCaret(); }
    default int getSelectionStart() { return current().getSelectionStart(); }
    default int getSelectionEnd() { return current().getSelectionEnd(); }
    default int getLeadSelectionOffset() { return current().getLeadSelectionOffset(); }
    default boolean hasSelection() { return current().hasSelection(); }
    default boolean hasSelection(boolean allCarets) {
        return allCarets ? getEditor().getCaretModel().getAllCarets().stream().anyMatch(Caret::hasSelection) : hasSelection();
    }
    default String getSelectedText() { return current().getSelectedText(); }
    default String getSelectedText(boolean allCarets) {
        if (!allCarets) return getSelectedText();
        return getEditor().getCaretModel().getAllCarets().stream()
            .map(c -> c.hasSelection() ? c.getSelectedText() : "").collect(Collectors.joining("\n"));
    }
}
