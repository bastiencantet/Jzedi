package com.intellij.psi.util;

import com.intellij.lang.Language;
import com.intellij.openapi.util.ModificationTracker;

@FunctionalInterface
public interface PsiModificationTracker extends ModificationTracker {
    default ModificationTracker forLanguage(Language language) { return this; }
}
