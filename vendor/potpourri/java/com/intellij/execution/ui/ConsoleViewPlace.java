package com.intellij.execution.ui;

import java.util.Objects;

public class ConsoleViewPlace {
    public static final ConsoleViewPlace UNKNOWN = new ConsoleViewPlace("Unknown");
    private final String name;
    public ConsoleViewPlace(String name) { this.name = Objects.requireNonNull(name); }
    @Override public String toString() { return name; }
}
