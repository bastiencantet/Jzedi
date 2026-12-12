package com.intellij.util.io;

import java.io.OutputStream;

public class DataOutputStream extends java.io.DataOutputStream {
    public DataOutputStream(OutputStream output) { super(output); }

    public int getWrittenBytesCount() { return size(); }
}
