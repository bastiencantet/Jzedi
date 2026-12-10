package com.intellij.openapi.actionSystem;

/** Metadata for an action whose implementation has not been instantiated. */
public abstract class ActionStub extends AnAction {
    public abstract String getClassName();
}
