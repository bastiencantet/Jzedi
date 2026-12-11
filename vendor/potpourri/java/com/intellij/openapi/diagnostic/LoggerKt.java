package com.intellij.openapi.diagnostic;

import java.util.concurrent.CancellationException;
import kotlin.ResultKt;

public final class LoggerKt {
    private LoggerKt() {}

    public static Object getOrLogException(Object result, Logger logger) throws Throwable {
        try {
            ResultKt.throwOnFailure(result);
            return result;
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (Exception failure) {
            logger.warn(failure);
            return null;
        }
    }
}
