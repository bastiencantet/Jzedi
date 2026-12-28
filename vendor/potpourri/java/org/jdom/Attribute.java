package org.jdom;

import java.util.Objects;

/** A name and value pair of an element without namespaces. */
public class Attribute {
    private final String name;
    private String value;

    public Attribute(String name, String value) {
        this.name = Objects.requireNonNull(name);
        this.value = Objects.requireNonNull(value);
    }

    public String getName() { return name; }
    public String getValue() { return value; }
    public Attribute setValue(String value) {
        this.value = Objects.requireNonNull(value);
        return this;
    }
}
