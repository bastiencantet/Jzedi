package com.intellij.util.io;

public final class VoidDataExternalizer implements DataExternalizer<Void> {
    public static final VoidDataExternalizer INSTANCE = new VoidDataExternalizer();
    @Override public void save(java.io.DataOutput output, Void value) {}
    @Override public Void read(java.io.DataInput input) { return null; }
}
