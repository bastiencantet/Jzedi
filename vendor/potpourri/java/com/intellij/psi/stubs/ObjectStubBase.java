package com.intellij.psi.stubs;

import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.UserDataHolderBase;

public abstract class ObjectStubBase<T extends Stub> extends UserDataHolderBase implements Stub {
    private static final Key<Boolean> DANGLING = Key.create("stub.dangling");
    protected final T myParent;
    public int id;

    public ObjectStubBase(T parent) { myParent = parent; }

    @Override public T getParentStub() { return myParent; }
    public boolean isDangling() { return Boolean.TRUE.equals(getUserData(DANGLING)); }
    public void markDangling() { putUserData(DANGLING, true); }
    public int getStubId() { return id; }
}
