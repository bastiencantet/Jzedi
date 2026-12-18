package com.intellij.codeInspection;

import com.intellij.util.ArrayFactory;
import java.util.Comparator;

public interface CommonProblemDescriptor {
    Comparator<CommonProblemDescriptor> DESCRIPTOR_COMPARATOR = Comparator.comparing(CommonProblemDescriptor::getDescriptionTemplate);
    CommonProblemDescriptor[] EMPTY_ARRAY = new CommonProblemDescriptor[0];
    ArrayFactory<CommonProblemDescriptor> ARRAY_FACTORY = CommonProblemDescriptor[]::new;

    String getDescriptionTemplate();
    QuickFix<?>[] getFixes();
}
