package com.intellij.openapi.application;

import kotlin.coroutines.AbstractCoroutineContextElement;
import kotlin.coroutines.CoroutineContext;

public final class ModalityKt {
    private ModalityKt() {}
    private static final CoroutineContext.Key KEY = new CoroutineContext.Key() {};
    private static final class Element extends AbstractCoroutineContextElement {
        final ModalityState state;
        Element(ModalityState state) { super(KEY); this.state = state; }
    }
    public static CoroutineContext.Element asContextElement(ModalityState state) { return new Element(state); }
    public static ModalityState contextModality(CoroutineContext context) {
        var element = (Element) context.get(KEY);
        return element == null ? ModalityState.defaultModalityState() : element.state;
    }
}
