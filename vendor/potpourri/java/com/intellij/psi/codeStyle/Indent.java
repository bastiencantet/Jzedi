package com.intellij.psi.codeStyle;

public interface Indent {
    boolean isGreaterThan(Indent other);
    Indent min(Indent other);
    Indent max(Indent other);
    Indent add(Indent other);
    Indent subtract(Indent other);
    boolean isZero();
}
