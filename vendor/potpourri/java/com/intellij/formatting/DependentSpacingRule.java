package com.intellij.formatting;

import java.util.EnumMap;

public final class DependentSpacingRule {
    public enum Trigger { HAS_LINE_FEEDS, DOES_NOT_HAVE_LINE_FEEDS }
    public enum Anchor { MIN_LINE_FEEDS, MAX_LINE_FEEDS }
    public static final DependentSpacingRule DEFAULT = new DependentSpacingRule(Trigger.HAS_LINE_FEEDS)
            .registerData(Anchor.MIN_LINE_FEEDS, 1);
    private final Trigger trigger;
    private final EnumMap<Anchor,Integer> data = new EnumMap<>(Anchor.class);
    public DependentSpacingRule(Trigger trigger) { this.trigger = trigger; }
    public Trigger getTrigger() { return trigger; }
    public DependentSpacingRule registerData(Anchor anchor, int value) { data.put(anchor, value); return this; }
    public boolean hasData(Anchor anchor) { return data.containsKey(anchor); }
    public int getData(Anchor anchor) {
        if (!hasData(anchor)) throw new IllegalArgumentException(anchor.name());
        return data.get(anchor);
    }
}
