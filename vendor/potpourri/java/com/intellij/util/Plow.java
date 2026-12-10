package com.intellij.util;

import com.intellij.openapi.progress.ProgressManager;
import kotlin.jvm.functions.Function1;
import kotlin.sequences.Sequence;

/** A lazy traversal whose consumer can stop processing early. */
public final class Plow<T> {
    public static final Companion Companion = new Companion();
    private final Function1<Processor<? super T>, Boolean> traversal;

    private Plow(Function1<Processor<? super T>, Boolean> traversal) { this.traversal = traversal; }

    public boolean process(Processor<? super T> consumer) {
        return traversal.invoke(consumer);
    }

    public <R> Plow<R> mapNotNull(Function1<? super T, ? extends R> transform) {
        return new Plow<>(consumer -> process(item -> {
            R value = transform.invoke(item);
            return value == null || consumer.process(value);
        }));
    }

    public <R> Plow<R> flatMap(Function1<? super T, ? extends Plow<R>> transform) {
        return new Plow<>(consumer -> process(item -> transform.invoke(item).process(consumer)));
    }

    public <R> Plow<R> flatMapSeq(Function1<? super T, ? extends Sequence<? extends R>> transform) {
        return new Plow<>(consumer -> process(item -> {
            var values = transform.invoke(item).iterator();
            while (values.hasNext()) if (!consumer.process(values.next())) return false;
            return true;
        }));
    }

    public T findAny() {
        var first = new java.util.concurrent.atomic.AtomicReference<T>();
        process(item -> {
            first.set(item);
            return false;
        });
        return first.get();
    }

    public Plow<T> cancellable() {
        return new Plow<>(consumer -> {
            ProgressManager.checkCanceled();
            return process(item -> {
                ProgressManager.checkCanceled();
                return consumer.process(item);
            });
        });
    }

    public static final class Companion {
        private Companion() {}

        public <T> Plow<T> of(Function1<Processor<? super T>, Boolean> traversal) {
            return new Plow<>(traversal);
        }

        public <T> Plow<T> ofIterable(Iterable<? extends T> items) {
            return of(consumer -> {
                for (T item : items) if (!consumer.process(item)) return false;
                return true;
            });
        }
    }
}
