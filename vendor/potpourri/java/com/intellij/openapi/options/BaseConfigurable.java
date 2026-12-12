package com.intellij.openapi.options;

public abstract class BaseConfigurable implements Configurable {
    protected boolean myModified;

    @Override public boolean isModified() { return myModified; }

    protected void setModified(boolean modified) { myModified = modified; }
}
