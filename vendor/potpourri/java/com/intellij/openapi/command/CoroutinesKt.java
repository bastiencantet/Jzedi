package com.intellij.openapi.command;

import java.util.concurrent.atomic.AtomicReference;
import kotlin.coroutines.Continuation;
import kotlin.jvm.functions.Function0;

public final class CoroutinesKt {
    private CoroutinesKt() {}

    public static <T> Object execute(WriteCommandAction.Builder builder, Function0<? extends T> action,
                                     Continuation<? super T> continuation) {
        var command = (WriteCommandAction.CommandBuilder) builder;
        return com.intellij.openapi.application.CoroutinesKt.edtWriteAction(() -> {
            command.validate();
            var result = new AtomicReference<T>();
            CommandProcessor.getInstance().executeCommand(command.project,
                    () -> result.set(action.invoke()), command.name, command.group,
                    new CommandProcessor.Options(command.recordForActiveDocument, command.globalUndo, command.confirmation));
            return result.get();
        }, continuation);
    }
}
