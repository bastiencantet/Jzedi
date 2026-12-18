package com.intellij.formatting;

public abstract class Alignment {
    public enum Anchor { LEFT, RIGHT }
    public static Alignment createAlignment() { return createAlignment(false); }
    public static Alignment createAlignment(boolean backward) { return createAlignment(backward, Anchor.LEFT); }
    public static Alignment createAlignment(boolean backward, Anchor anchor) { return new Group(null, backward, anchor); }
    public static Alignment createChildAlignment(Alignment parent) { return new Group(parent, false, Anchor.LEFT); }
    static final class Group extends Alignment {
        final Alignment parent;
        final boolean backward;
        final Anchor anchor;
        Group(Alignment parent, boolean backward, Anchor anchor) {
            this.parent = parent;
            this.backward = backward;
            this.anchor = anchor;
        }
    }
}
