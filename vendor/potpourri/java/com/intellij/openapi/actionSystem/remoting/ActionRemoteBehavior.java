package com.intellij.openapi.actionSystem.remoting;

import com.intellij.openapi.util.Key;

/** Describes where an action is intended to run in remote development. */
public enum ActionRemoteBehavior {
    FrontendOnly,
    FrontendThenBackend,
    FrontendOtherwiseBackend,
    BackendOnly,
    BackendThenFrontend,
    Duplicated,
    Disabled;

    public static final Key<Boolean> SKIP_FALLBACK_UPDATE = Key.create("SKIP_FALLBACK_UPDATE");
}
