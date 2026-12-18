package com.intellij.codeInspection;

import com.intellij.openapi.module.Module;

public interface ModuleProblemDescriptor extends CommonProblemDescriptor {
    Module getModule();
}
