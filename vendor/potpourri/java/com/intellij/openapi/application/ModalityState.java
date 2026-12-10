package com.intellij.openapi.application;

/** Headless workers have no modal Swing event loop. */
public final class ModalityState {
    private static final ModalityState NON_MODAL = new ModalityState();
    private static final ModalityState ANY = new ModalityState();
    private ModalityState() {}
    public static ModalityState nonModal() { return NON_MODAL; }
    public static ModalityState defaultModalityState() { return NON_MODAL; }
    public static ModalityState current() { return NON_MODAL; }
    public static ModalityState any() { return ANY; }
}
