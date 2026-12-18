package com.intellij.ui.dsl.gridLayout;

public interface UnscaledGapsY {
    Companion Companion = new Companion();
    UnscaledGapsY EMPTY = UnscaledGapsYKt.UnscaledGapsY(0, 0);

    final class Companion {
        private Companion() {}
    }

    int getTop();
    int getBottom();
    default int getHeight() { return getTop() + getBottom(); }
    UnscaledGapsY copy(int top, int bottom);

    static UnscaledGapsY copy$default(UnscaledGapsY source, int top, int bottom, int mask, Object marker) {
        if (marker != null) throw new UnsupportedOperationException("Super calls with default arguments");
        return source.copy((mask & 1) == 0 ? top : source.getTop(),
                (mask & 2) == 0 ? bottom : source.getBottom());
    }
}
