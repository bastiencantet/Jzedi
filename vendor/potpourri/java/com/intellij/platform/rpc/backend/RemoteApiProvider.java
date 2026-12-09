package com.intellij.platform.rpc.backend;

import fleet.rpc.RemoteApi;
import fleet.rpc.RemoteApiDescriptor;
import kotlin.jvm.functions.Function0;

public interface RemoteApiProvider {
    void remoteApis(Sink sink);
    interface Sink {
        <T extends RemoteApi<?>> void remoteApi(RemoteApiDescriptor<T> descriptor, Function0<T> factory);
    }
}
