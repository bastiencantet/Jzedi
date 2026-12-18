package com.intellij.codeInspection;

import java.util.Objects;

public class CommonProblemDescriptorImpl implements CommonProblemDescriptor {
    private final String description;
    private final QuickFix<?>[] fixes;

    CommonProblemDescriptorImpl(String description, QuickFix<?>[] fixes) {
        this.description = Objects.requireNonNull(description);
        this.fixes = fixes == null ? null : fixes.clone();
    }

    @Override public String getDescriptionTemplate() { return description; }
    @Override public QuickFix<?>[] getFixes() { return fixes == null ? null : fixes.clone(); }
    @Override public String toString() { return description; }
}
