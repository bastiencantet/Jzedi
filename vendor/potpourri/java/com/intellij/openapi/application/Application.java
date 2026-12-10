package com.intellij.openapi.application;

public interface Application extends com.intellij.openapi.components.ComponentManagerEx {
    <T> T getService(Class<T> type);
    void runReadAction(Runnable operation);
    void runWriteAction(Runnable operation);
    boolean isReadAccessAllowed();
    boolean isWriteAccessAllowed();
    boolean isDisposed();
    default boolean isHeadlessEnvironment() { return java.awt.GraphicsEnvironment.isHeadless(); }
    default boolean isUnitTestMode() { return false; }
    default boolean isDispatchThread() { return javax.swing.SwingUtilities.isEventDispatchThread(); }
    default void assertIsDispatchThread() {
        if (!isDispatchThread()) throw new IllegalStateException("Expected the Swing event dispatch thread");
    }

    default void invokeLater(Runnable action) {
        com.intellij.util.concurrency.EdtExecutorService.getInstance().execute(() -> {
            if (!isDisposed()) action.run();
        });
    }

    default void invokeLater(Runnable action, ModalityState state) { invokeLater(action); }
}
