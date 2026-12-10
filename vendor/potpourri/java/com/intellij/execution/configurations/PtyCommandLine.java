package com.intellij.execution.configurations;

import com.intellij.execution.process.ProcessNotCreatedException;

public class PtyCommandLine extends GeneralCommandLine {
    @Override public Process createProcess() throws ProcessNotCreatedException {
        throw new ProcessNotCreatedException("Pseudo-terminal execution is unavailable", this);
    }
}
