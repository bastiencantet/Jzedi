package com.intellij.openapi.observable.properties;

public final class AtomicBooleanProperty extends AtomicProperty<Boolean> {
    public AtomicBooleanProperty(boolean initial) { super(initial); }

    @Override public Boolean get() { return super.get(); }
    public void set(boolean value) { super.set(value); }
}
