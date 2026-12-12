package com.intellij.find.editorHeaderActions;

import com.intellij.find.SearchSession;

public final class ToggleWholeWordsOnlyAction extends EditorHeaderToggleAction implements Embeddable {
    public ToggleWholeWordsOnlyAction() { super("Whole Words"); }

    @Override protected boolean isSelected(SearchSession session) { return session.getFindModel().isWholeWordsOnly(); }
    @Override protected void setSelected(SearchSession session, boolean selected) {
        session.getFindModel().setWholeWordsOnly(selected);
    }
}
