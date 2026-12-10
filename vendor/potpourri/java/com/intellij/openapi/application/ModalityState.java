package com.intellij.openapi.application;

/** Modality tokens used by the Swing dispatch APIs. */
public final class ModalityState {
    private static final ModalityState NON_MODAL = new ModalityState();
    private static final ModalityState ANY = new ModalityState();
    private ModalityState() {}
    public static ModalityState nonModal() { return NON_MODAL; }
    public static ModalityState defaultModalityState() { return NON_MODAL; }
    public static ModalityState current() { return NON_MODAL; }
    public static ModalityState stateForComponent(java.awt.Component component) { return current(); }
    public static ModalityState any() { return ANY; }
}
