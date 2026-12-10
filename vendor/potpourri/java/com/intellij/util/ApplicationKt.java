package com.intellij.util;

import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;

public final class ApplicationKt {
    private ApplicationKt() {}
    public static Application getApplication() { return ApplicationManager.getApplication(); }
}
