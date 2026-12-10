package com.intellij.openapi.roots;

public class OrderRootType {
    public static final OrderRootType CLASSES = new OrderRootType("CLASSES");
    public static final OrderRootType SOURCES = new OrderRootType("SOURCES");
    public static final OrderRootType DOCUMENTATION = new OrderRootType("DOCUMENTATION");

    private final String name;

    protected OrderRootType(String name) { this.name = name; }

    @Override public String toString() { return name; }
}
