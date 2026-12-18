package com.intellij.codeInspection;

public interface LocalQuickFixProvider {
    LocalQuickFix[] getQuickFixes();
}
