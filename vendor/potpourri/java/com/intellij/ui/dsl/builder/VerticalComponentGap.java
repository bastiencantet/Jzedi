package com.intellij.ui.dsl.builder;

import kotlin.jvm.internal.DefaultConstructorMarker;

/** Overrides either of the vertical component gaps. A null side keeps its default. */
public record VerticalComponentGap(Boolean top, Boolean bottom) {
    public static final VerticalComponentGap NONE = new VerticalComponentGap(false, false);
    public static final VerticalComponentGap BOTH = new VerticalComponentGap(true, true);

    public VerticalComponentGap() {
        this(null, null);
    }

    public VerticalComponentGap(Boolean top, Boolean bottom, int mask, DefaultConstructorMarker marker) {
        this((mask & 1) == 0 ? top : null, (mask & 2) == 0 ? bottom : null);
    }

    public Boolean getTop() { return top; }
    public Boolean getBottom() { return bottom; }
}
