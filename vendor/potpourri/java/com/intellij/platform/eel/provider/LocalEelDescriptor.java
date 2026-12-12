package com.intellij.platform.eel.provider;

import com.intellij.platform.eel.EelDescriptor;

public final class LocalEelDescriptor implements EelDescriptor {
    public static final LocalEelDescriptor INSTANCE = new LocalEelDescriptor();

    private LocalEelDescriptor() {}
}
