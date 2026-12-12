package com.intellij.find.editorHeaderActions;

import com.intellij.find.SearchSession;
import com.intellij.openapi.actionSystem.AnActionEvent;

public final class NextOccurrenceAction extends PrevNextOccurrenceAction {
    public NextOccurrenceAction() { this(true); }
    public NextOccurrenceAction(boolean search) { super("Next Match", search, true); }

    @Override public void actionPerformed(AnActionEvent event) {
        var session = SearchSession.KEY.getData(event.getDataContext());
        if (session != null) session.searchForward();
    }
}
