package com.intellij.openapi.application;

import java.util.EventListener;

/** Write action events of one plugin window. The bridge has no exit or restart to announce. */
public interface ApplicationListener extends EventListener {
    default boolean canExitApplication() { return true; }
    default boolean canRestartApplication() { return canExitApplication(); }
    default void applicationExiting() {}
    default void beforeWriteActionStart(Object action) {}
    default void writeActionStarted(Object action) {}
    default void writeActionFinished(Object action) {}
    default void afterWriteActionFinished(Object action) {}
}
