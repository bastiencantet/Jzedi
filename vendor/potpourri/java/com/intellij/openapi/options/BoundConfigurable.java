package com.intellij.openapi.options;

import kotlin.jvm.internal.DefaultConstructorMarker;

public abstract class BoundConfigurable extends DslConfigurableBase implements Configurable {
    private final String displayName, helpTopic;

    public BoundConfigurable(String displayName, String helpTopic) {
        this.displayName = displayName;
        this.helpTopic = helpTopic;
    }

    public BoundConfigurable(String displayName, String helpTopic, int mask, DefaultConstructorMarker marker) {
        this(displayName, (mask & 2) != 0 ? null : helpTopic);
    }

    public String getDisplayName() { return displayName; }
    public String getHelpTopic() { return helpTopic; }
}
