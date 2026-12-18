package com.intellij.util;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProgressManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

public abstract class AbstractQuery<T> implements Query<T> {
    protected abstract boolean processResults(Processor<? super T> processor);

    public static <T> Query<T> from(Predicate<Processor<? super T>> action) {
        return new AbstractQuery<>() {
            @Override protected boolean processResults(Processor<? super T> processor) { return action.test(processor); }
        };
    }

    @Override public Collection<T> findAll() {
        var values = new ArrayList<T>();
        forEach((Processor<T>) values::add);
        return values;
    }
    @Override public T findFirst() {
        var first = new AtomicReference<T>();
        forEach((Processor<T>) value -> { first.set(value); return false; });
        return first.get();
    }
    @Override public boolean forEach(Processor<? super T> processor) {
        ProgressManager.checkCanceled();
        return processResults(value -> {
            ProgressManager.checkCanceled();
            return processor.process(value);
        });
    }
    protected static <T> boolean delegateProcessResults(Query<T> query, Processor<? super T> processor) {
        return query.forEach(processor);
    }
    public static <T> Query<T> wrapInReadAction(Query<? extends T> query) {
        return from(out -> ReadAction.compute(() -> query.forEach(out)));
    }
}
