package com.intellij.openapi.util;

/** A platform compatibility revision and the code of the host exposing it. */
public final class BuildNumber {
    private final String productCode;
    private final String revision;
    private final int baseline;

    public BuildNumber(String productCode, String revision) {
        if (!productCode.matches("[A-Z]{1,8}") || !revision.matches("[1-9]\\d{0,3}(?:\\.\\d{1,9}){0,4}"))
            throw new IllegalArgumentException("Invalid platform compatibility revision");
        this.productCode = productCode;
        this.revision = revision;
        int dot = revision.indexOf('.');
        baseline = Integer.parseInt(dot == -1 ? revision : revision.substring(0, dot));
    }

    public String getProductCode() { return productCode; }
    public int getBaselineVersion() { return baseline; }
    public String asString() { return productCode + "-" + revision; }
    @Override public String toString() { return asString(); }
}
