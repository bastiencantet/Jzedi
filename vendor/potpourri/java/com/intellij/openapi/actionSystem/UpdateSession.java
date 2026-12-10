package com.intellij.openapi.actionSystem;

public interface UpdateSession {
    Presentation presentation(AnAction action);
    Iterable<AnAction> expandedChildren(ActionGroup group);
}
