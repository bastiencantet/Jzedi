package com.intellij.openapi.progress;

import kotlin.jvm.functions.Function2;

public final class CoroutinesKt {
    public static Object runBlockingMaybeCancellable(Function2<?, ?, ?> action) throws Throwable {
        ProgressManager.checkCanceled();
        Object result = runBlockingCancellable(action);
        ProgressManager.checkCanceled();
        return result;
    }

    /** Use the installed coroutine runtime so suspension and thread interruption are preserved. */
    public static Object runBlockingCancellable(Function2<?, ?, ?> action) throws Throwable {
        ClassLoader loader = action.getClass().getClassLoader();
        Class<?> context = loader.loadClass("kotlin.coroutines.CoroutineContext");
        Object empty = loader.loadClass("kotlin.coroutines.EmptyCoroutineContext").getField("INSTANCE").get(null);
        try {
            return loader.loadClass("kotlinx.coroutines.BuildersKt").getMethod("runBlocking", context, Function2.class)
                .invoke(null, empty, action);
        } catch (java.lang.reflect.InvocationTargetException failure) {
            throw failure.getCause();
        }
    }
}
