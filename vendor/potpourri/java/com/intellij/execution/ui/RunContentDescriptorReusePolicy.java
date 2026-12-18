package com.intellij.execution.ui;

public abstract class RunContentDescriptorReusePolicy {
    public static final RunContentDescriptorReusePolicy DEFAULT = new RunContentDescriptorReusePolicy() {
        @Override public boolean canBeReusedBy(RunContentDescriptor descriptor) { return !descriptor.isContentReuseProhibited(); }
    };

    public abstract boolean canBeReusedBy(RunContentDescriptor descriptor);
}
