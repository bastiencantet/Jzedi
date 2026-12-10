package com.intellij.platform.util.progress;

import kotlin.coroutines.AbstractCoroutineContextElement;
import kotlin.coroutines.CoroutineContext;

public final class ProgressReporter0 extends AbstractCoroutineContextElement {
    static final CoroutineContext.Key KEY = new CoroutineContext.Key() {};
    private final String title;
    public ProgressReporter0(String title) { super(KEY); this.title = title; }
    public String getTitle() { return title; }
}
