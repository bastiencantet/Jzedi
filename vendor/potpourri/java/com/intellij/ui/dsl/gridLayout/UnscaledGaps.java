package com.intellij.ui.dsl.gridLayout;

public interface UnscaledGaps {
    Companion Companion = new Companion();
    UnscaledGaps EMPTY = UnscaledGapsKt.UnscaledGaps(0, 0, 0, 0);

    final class Companion {
        private Companion() {}
    }

    int getTop();
    int getLeft();
    int getBottom();
    int getRight();
    default int getWidth() { return getLeft() + getRight(); }
    default int getHeight() { return getTop() + getBottom(); }
    UnscaledGaps copy(int top, int left, int bottom, int right);

    static UnscaledGaps copy$default(UnscaledGaps source, int top, int left, int bottom, int right, int mask, Object marker) {
        if (marker != null) throw new UnsupportedOperationException("Super calls with default arguments");
        return source.copy((mask & 1) == 0 ? top : source.getTop(),
                (mask & 2) == 0 ? left : source.getLeft(),
                (mask & 4) == 0 ? bottom : source.getBottom(),
                (mask & 8) == 0 ? right : source.getRight());
    }
}
