package com.intellij.util;

import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class QueryFactory<R, P> {
    private final CopyOnWriteArrayList<QueryExecutor<R, P>> executors = new CopyOnWriteArrayList<>();
    public void registerExecutor(QueryExecutor<R, P> executor) { executors.addIfAbsent(executor); }
    public void unregisterExecutor(QueryExecutor<R, P> executor) { executors.remove(executor); }
    protected List<QueryExecutor<R, P>> getExecutors() { return List.copyOf(executors); }
    public boolean hasAnyExecutors() { return !getExecutors().isEmpty(); }
    public Query<R> createQuery(P parameters) {
        return AbstractQuery.from(out -> {
            for (var executor : getExecutors()) if (!executor.execute(parameters, out)) return false;
            return true;
        });
    }
    public final Query<R> createUniqueResultsQuery(P parameters) {
        return createUniqueResultsQuery(parameters, value -> value);
    }
    public final <T> Query<R> createUniqueResultsQuery(P parameters, Function<? super R, ? extends T> key) {
        return AbstractQuery.from(out -> {
            var seen = new HashSet<T>();
            return createQuery(parameters).forEach((Processor<R>) value -> !seen.add(key.fun(value)) || out.process(value));
        });
    }
}
