package com.intellij.find.editorHeaderActions;

import com.intellij.find.SearchSession;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ToggleAction;
import com.intellij.openapi.project.DumbAware;

public abstract class EditorHeaderToggleAction extends ToggleAction implements DumbAware {
    protected EditorHeaderToggleAction(String title) { super(title); }

    protected abstract boolean isSelected(SearchSession session);
    protected abstract void setSelected(SearchSession session, boolean selected);

    @Override public boolean isSelected(AnActionEvent event) {
        var session = SearchSession.KEY.getData(event.getDataContext());
        return session != null && isSelected(session);
    }

    @Override public void setSelected(AnActionEvent event, boolean value) {
        var session = SearchSession.KEY.getData(event.getDataContext());
        if (session != null) setSelected(session, value);
    }

    @Override public void update(AnActionEvent event) {
        super.update(event);
        event.getPresentation().setEnabled(SearchSession.KEY.getData(event.getDataContext()) != null);
    }
}
