package com.intellij.platform.runtime.product;

public final class ProductMode {
    public static final ProductMode MONOLITH = new ProductMode("monolith");
    public static final ProductMode FRONTEND = new ProductMode("frontend");
    public static final ProductMode BACKEND = new ProductMode("backend");

    private final String id;

    private ProductMode(String id) { this.id = id; }
    public String getId() { return id; }

    public static ProductMode findById(String id) {
        return switch (id) {
            case "monolith" -> MONOLITH;
            case "frontend" -> FRONTEND;
            case "backend" -> BACKEND;
            default -> null;
        };
    }
}
