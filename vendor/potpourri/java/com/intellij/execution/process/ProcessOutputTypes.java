package com.intellij.execution.process;

import com.intellij.openapi.util.Key;

public interface ProcessOutputTypes {
    Key<?> STDOUT = ProcessOutputType.STDOUT;
    Key<?> STDERR = ProcessOutputType.STDERR;
    Key<?> SYSTEM = ProcessOutputType.SYSTEM;
}
