package com.intellij.ui.dsl.builder;

import java.util.Objects;

public final class AlignKt {
    private AlignKt() {}

    record Axes(AlignX x, AlignY y) implements Align {
        Axes { Objects.requireNonNull(x); Objects.requireNonNull(y); }
    }

    public static Align plus(AlignX x, AlignY y) { return new Axes(x, y); }
    public static Align plus(AlignY y, AlignX x) { return new Axes(x, y); }
}
