package com.intellij.util;

import java.util.Collection;
import java.util.Objects;

public class CollectionQuery<T> extends AbstractQuery<T> {
    private final Collection<T> values;
    public CollectionQuery(Collection<T> values) { this.values = Objects.requireNonNull(values); }
    @Override protected boolean processResults(Processor<? super T> processor) {
        for (T value : values) if (!processor.process(value)) return false;
        return true;
    }
}
