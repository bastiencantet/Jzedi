package com.intellij.openapi.vfs;

public final class VirtualFilePropertyEvent extends VirtualFileEvent {
    private final String propertyName;
    private final Object oldValue;
    private final Object newValue;

    public VirtualFilePropertyEvent(Object requestor, VirtualFile file, String propertyName,
                                   Object oldValue, Object newValue) {
        super(requestor, file);
        this.propertyName = propertyName;
        this.oldValue = oldValue;
        this.newValue = newValue;
    }

    public String getPropertyName() { return propertyName; }
    public Object getOldValue() { return oldValue; }
    public Object getNewValue() { return newValue; }
}
