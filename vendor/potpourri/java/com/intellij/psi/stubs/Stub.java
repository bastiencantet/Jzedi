package com.intellij.psi.stubs;

import java.util.List;

public interface Stub {
    Stub getParentStub();
    List<? extends Stub> getChildrenStubs();
    ObjectStubSerializer<?, ? extends Stub> getStubType();
    default ObjectStubSerializer<?, ? extends Stub> getStubSerializer() { return getStubType(); }
}
