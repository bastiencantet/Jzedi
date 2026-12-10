package com.intellij.util.ui;

import javax.swing.SwingUtilities;

public final class EDT {
    private EDT() {}
    public static boolean isCurrentThreadEdt() { return SwingUtilities.isEventDispatchThread(); }
    public static void assertIsEdt() {
        if (!isCurrentThreadEdt()) throw new IllegalStateException("Expected the Swing dispatch thread");
    }
}
