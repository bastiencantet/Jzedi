package com.intellij.ui;

public final class ExperimentalUI {
    private ExperimentalUI() {}
    public static final Companion Companion = new Companion();

    // The headless Swing bridge does not install IntelliJ's New UI look and feel.
    public static boolean isNewUI() { return false; }

    public static final class Companion {
        private Companion() {}
        public boolean isNewUI() { return ExperimentalUI.isNewUI(); }
    }
}
