package com.intellij.execution.services;

import com.intellij.ui.content.ContentUI;

public final class ServiceViewUIUtils {
    private ServiceViewUIUtils() {}

    public static ContentUI getServicesAlignedTabbedPaneContentUI() { return () -> true; }
    public static boolean isNewServicesUIEnabled() { return true; }
}
