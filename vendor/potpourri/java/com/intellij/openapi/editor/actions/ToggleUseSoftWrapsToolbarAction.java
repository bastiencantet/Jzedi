package com.intellij.openapi.editor.actions;

import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.ToggleAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.impl.softwrap.SoftWrapAppliancePlaces;

public class ToggleUseSoftWrapsToolbarAction extends ToggleAction {
    public ToggleUseSoftWrapsToolbarAction(SoftWrapAppliancePlaces place) { super("Soft Wraps"); }

    protected Editor getEditor(AnActionEvent event) { return event.getData(CommonDataKeys.EDITOR); }

    @Override public boolean isSelected(AnActionEvent event) {
        Editor editor = getEditor(event);
        return editor != null && editor.getSettings().isUseSoftWraps();
    }

    @Override public void setSelected(AnActionEvent event, boolean selected) {
        Editor editor = getEditor(event);
        if (editor != null) editor.getSettings().setUseSoftWraps(selected);
    }

    @Override public void update(AnActionEvent event) {
        super.update(event);
        event.getPresentation().setEnabled(getEditor(event) != null);
    }
}
