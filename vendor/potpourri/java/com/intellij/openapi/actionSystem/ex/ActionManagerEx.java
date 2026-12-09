package com.intellij.openapi.actionSystem.ex;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.application.ApplicationManager;

public class ActionManagerEx extends ActionManager {
    public static ActionManagerEx getInstanceEx() {
        return ApplicationManager.getApplication().getService(ActionManagerEx.class);
    }
}
