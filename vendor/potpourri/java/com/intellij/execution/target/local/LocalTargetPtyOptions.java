package com.intellij.execution.target.local;

import com.intellij.execution.process.LocalPtyOptions;
import com.intellij.execution.target.PtyOptions;

public final class LocalTargetPtyOptions implements PtyOptions {
    private final LocalPtyOptions options;

    public LocalTargetPtyOptions(LocalPtyOptions options) {
        this.options = java.util.Objects.requireNonNull(options);
    }

    public LocalPtyOptions getLocalPtyOptions() { return options; }
    @Override public int getInitialColumns() { return options.getInitialColumns(); }
    @Override public int getInitialRows() { return options.getInitialRows(); }
}
