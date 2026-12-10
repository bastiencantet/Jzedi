package com.intellij.psi.tree;

public class IElementType {
    private final String kind;
    public IElementType(String kind) { this.kind = kind; }
    @Override public String toString() { return kind; }
}
