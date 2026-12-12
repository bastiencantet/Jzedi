package com.intellij.psi.stubs;

import java.io.IOException;

public interface ObjectStubSerializer<T extends Stub, P extends Stub> {
    String getExternalId();
    void serialize(T stub, StubOutputStream output) throws IOException;
    T deserialize(StubInputStream input, P parent) throws IOException;
    void indexStub(T stub, IndexSink sink);
    default boolean isAlwaysLeaf(StubBase<?> stub) { return false; }
}
