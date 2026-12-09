package com.intellij.openapi.application;

public interface Application extends com.intellij.openapi.components.ComponentManager {
    <T> T getService(Class<T> type);
    default void runWriteAction(Runnable operation) { operation.run(); }
    default boolean isHeadlessEnvironment() { return java.awt.GraphicsEnvironment.isHeadless(); }
    default boolean isUnitTestMode() { return false; }
    default boolean isDispatchThread() { return javax.swing.SwingUtilities.isEventDispatchThread(); }
    default void invokeLater(Runnable action) { javax.swing.SwingUtilities.invokeLater(action); }
}
