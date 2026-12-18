package com.intellij.codeInspection;

import com.intellij.codeInsight.intention.FileModifier;
import java.util.Arrays;
import java.util.Objects;

public interface LocalQuickFix extends QuickFix<ProblemDescriptor>, FileModifier {
    LocalQuickFix[] EMPTY_ARRAY = new LocalQuickFix[0];

    default boolean availableInBatchMode() { return true; }

    static LocalQuickFix[] notNullElements(LocalQuickFix fix) {
        return fix == null ? EMPTY_ARRAY : new LocalQuickFix[] {fix};
    }

    static LocalQuickFix[] notNullElements(LocalQuickFix... fixes) {
        return fixes == null ? EMPTY_ARRAY : Arrays.stream(fixes).filter(Objects::nonNull).toArray(LocalQuickFix[]::new);
    }
}
