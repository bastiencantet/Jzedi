package com.intellij.openapi.components;

import kotlin.coroutines.Continuation;

public interface ComponentManagerEx extends ComponentManager {
    default <T> Object getServiceAsync(Class<T> type, Continuation<? super T> continuation) {
        // The local service cache completes synchronously. Kotlin resumes the caller on return.
        return getService(type);
    }
}
