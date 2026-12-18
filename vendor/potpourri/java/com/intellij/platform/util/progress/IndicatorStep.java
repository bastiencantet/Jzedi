package com.intellij.platform.util.progress;

import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import kotlin.coroutines.AbstractCoroutineContextElement;
import kotlin.coroutines.CoroutineContext;

/** Carries the originating indicator across coroutine thread changes. */
final class IndicatorStep extends AbstractCoroutineContextElement implements ProgressReporter0 {
    static final CoroutineContext.Key KEY = new CoroutineContext.Key() {};
    private final ProgressIndicator indicator;
    private final double start;
    private final double extent;
    private double allocated;
    private boolean reporting;

    IndicatorStep(String title) {
        this(EmptyProgressIndicator.notNullize(ProgressManager.getInstance().getProgressIndicator()), 0, 1, title);
    }

    private IndicatorStep(ProgressIndicator indicator, double start, double extent, String title) {
        super(KEY);
        this.indicator = indicator;
        this.start = start;
        this.extent = extent;
        if (title != null) indicator.setText(title);
    }

    @Override public synchronized ProgressReporter0 step(double size, String title) {
        if (reporting) throw new IllegalStateException("The current step is reporting raw progress");
        if (!Double.isFinite(size) || size < 0 || allocated + size > 1 + 1e-12)
            throw new IllegalArgumentException("Invalid child progress span");
        var child = new IndicatorStep(indicator, start + allocated * extent, size * extent, title);
        allocated += size;
        return child;
    }

    @Override public synchronized RawProgressReporter rawReporter() {
        if (allocated != 0 || reporting) throw new IllegalStateException("Progress step already in use");
        reporting = true;
        return new RawProgressReporter() {
            @Override public void text(String text) { indicator.setText(text); }
            @Override public void details(String details) { indicator.setText2(details); }
            @Override public void fraction(Double fraction) {
                if (fraction == null) {
                    indicator.setIndeterminate(true);
                    return;
                }
                if (!Double.isFinite(fraction) || fraction < 0 || fraction > 1)
                    throw new IllegalArgumentException("Progress fraction must be between zero and one");
                indicator.setIndeterminate(false);
                indicator.setFraction(start + extent * fraction);
            }
        };
    }

    synchronized RawProgressReporterHandle acquire() {
        if (reporting || allocated != 0) return null;
        return new Handle(rawReporter());
    }

    private static final class Handle implements RawProgressReporterHandle, RawProgressReporter {
        private RawProgressReporter target;
        Handle(RawProgressReporter target) { this.target = target; }

        private RawProgressReporter active() {
            if (target == null) throw new IllegalStateException("Progress reporter is closed");
            return target;
        }
        @Override public synchronized RawProgressReporter getReporter() { active(); return this; }
        @Override public synchronized void text(String text) { active().text(text); }
        @Override public synchronized void details(String text) { active().details(text); }
        @Override public synchronized void fraction(Double fraction) { active().fraction(fraction); }
        @Override public synchronized void close() { target = null; }
    }
}
