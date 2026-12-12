package com.intellij.openapi.options;

import java.util.Objects;
import kotlin.jvm.internal.DefaultConstructorMarker;

public abstract class BoundSearchableConfigurable extends BoundConfigurable implements SearchableConfigurable {
    private final String id;

    public BoundSearchableConfigurable(String displayName, String helpTopic, String id) {
        super(Objects.requireNonNull(displayName), Objects.requireNonNull(helpTopic));
        this.id = Objects.requireNonNull(id);
    }

    public BoundSearchableConfigurable(String displayName, String helpTopic, String id,
                                        int mask, DefaultConstructorMarker marker) {
        this(displayName, helpTopic, (mask & 4) != 0 ? helpTopic : id);
    }

    @Override public String getId() { return id; }
}
