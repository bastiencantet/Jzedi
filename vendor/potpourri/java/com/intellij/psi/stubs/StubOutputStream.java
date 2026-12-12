package com.intellij.psi.stubs;

import com.intellij.util.io.AbstractStringEnumerator;
import com.intellij.util.io.DataInputOutputUtil;
import com.intellij.util.io.DataOutputStream;
import com.intellij.util.io.IOUtil;
import com.intellij.util.io.StringRef;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Objects;

public class StubOutputStream extends DataOutputStream {
    private final AbstractStringEnumerator names;

    public StubOutputStream(OutputStream output, AbstractStringEnumerator names) {
        super(Objects.requireNonNull(output));
        this.names = Objects.requireNonNull(names);
    }

    public void writeUTFFast(String value) throws IOException { IOUtil.writeUTF(this, value); }

    public void writeName(String name) throws IOException {
        if (name == null) {
            writeVarInt(0);
        } else {
            StringRef.fromString(name).writeTo(this, names);
        }
    }

    public void writeVarInt(int value) throws IOException { DataInputOutputUtil.writeINT(this, value); }
}
