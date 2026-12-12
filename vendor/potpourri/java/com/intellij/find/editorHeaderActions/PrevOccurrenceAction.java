package com.intellij.find.editorHeaderActions;

import com.intellij.find.SearchSession;
import com.intellij.openapi.actionSystem.AnActionEvent;

public final class PrevOccurrenceAction extends PrevNextOccurrenceAction {
    public PrevOccurrenceAction() { this(true); }
    public PrevOccurrenceAction(boolean search) { super("Previous Match", search, false); }

    @Override public void actionPerformed(AnActionEvent event) {
        var session = SearchSession.KEY.getData(event.getDataContext());
        if (session != null) session.searchBackward();
    }
}
