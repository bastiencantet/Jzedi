package com.intellij.find.editorHeaderActions;

import com.intellij.find.SearchSession;

public final class ToggleMatchCase extends EditorHeaderToggleAction implements Embeddable {
    public ToggleMatchCase() { super("Match Case"); }

    @Override protected boolean isSelected(SearchSession session) { return session.getFindModel().isCaseSensitive(); }
    @Override protected void setSelected(SearchSession session, boolean selected) {
        session.getFindModel().setCaseSensitive(selected);
    }
}
