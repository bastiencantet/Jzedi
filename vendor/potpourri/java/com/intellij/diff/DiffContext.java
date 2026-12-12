package com.intellij.diff;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.openapi.util.UserDataHolderBase;

public abstract class DiffContext implements UserDataHolder, FocusableContext {
    protected final UserDataHolderBase myUserDataHolder = new UserDataHolderBase();

    public abstract Project getProject();
    public abstract boolean isWindowFocused();

    @Override public <T> T getUserData(Key<T> key) { return myUserDataHolder.getUserData(key); }
    @Override public <T> void putUserData(Key<T> key, T value) { myUserDataHolder.putUserData(key, value); }
}
