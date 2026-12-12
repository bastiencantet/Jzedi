package com.intellij.find.editorHeaderActions;

import com.intellij.find.SearchSession;

public final class ToggleRegex extends EditorHeaderToggleAction implements Embeddable {
    public ToggleRegex() { super("Regex"); }

    @Override protected boolean isSelected(SearchSession session) { return session.getFindModel().isRegularExpressions(); }
    @Override protected void setSelected(SearchSession session, boolean selected) {
        session.getFindModel().setRegularExpressions(selected);
    }
}
