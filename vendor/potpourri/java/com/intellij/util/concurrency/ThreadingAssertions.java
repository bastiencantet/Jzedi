package com.intellij.util.concurrency;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import javax.swing.SwingUtilities;

public final class ThreadingAssertions {
    private ThreadingAssertions() {}

    public static void assertEventDispatchThread() {
        require(SwingUtilities.isEventDispatchThread(), "Expected the event dispatch thread");
    }

    public static void assertBackgroundThread() {
        require(!SwingUtilities.isEventDispatchThread(), "Expected a background thread");
    }

    public static void assertReadAccess() {
        require(ApplicationManager.getApplication().isReadAccessAllowed(), "Expected read access");
    }

    public static void assertWriteAccess() {
        require(ApplicationManager.getApplication().isWriteAccessAllowed(), "Expected write access");
    }

    public static void assertNoReadAccess() {
        require(!ApplicationManager.getApplication().isReadAccessAllowed(), "Expected no read access");
    }

    public static void softAssertEventDispatchThread() {
        warnUnless(SwingUtilities.isEventDispatchThread(), "Expected the event dispatch thread");
    }

    public static void softAssertReadAccess() {
        warnUnless(ApplicationManager.getApplication().isReadAccessAllowed(), "Expected read access");
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalStateException(message);
    }

    private static void warnUnless(boolean valid, String message) {
        if (!valid) Logger.getInstance(ThreadingAssertions.class).warn(message);
    }
}
