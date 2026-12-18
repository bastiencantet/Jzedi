package com.intellij.util;

@FunctionalInterface
public interface QueryExecutor<R, P> {
    boolean execute(P parameters, Processor<? super R> processor);
}
