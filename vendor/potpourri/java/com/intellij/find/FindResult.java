package com.intellij.find;

public final class FindResult extends com.intellij.openapi.util.TextRange {
    private final boolean found;
    FindResult(int start, int end, boolean found) {
        super(start, end);
        this.found = found;
    }
    public boolean isStringFound() { return found; }
}
