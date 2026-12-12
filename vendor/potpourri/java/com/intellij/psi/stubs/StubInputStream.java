package com.intellij.psi.stubs;

import com.intellij.util.io.AbstractStringEnumerator;
import com.intellij.util.io.DataInputOutputUtil;
import com.intellij.util.io.IOUtil;
import com.intellij.util.io.StringRef;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

public class StubInputStream extends DataInputStream {
    private final AbstractStringEnumerator names;

    public StubInputStream(InputStream input, AbstractStringEnumerator names) {
        super(Objects.requireNonNull(input));
        this.names = Objects.requireNonNull(names);
    }

    public String readUTFFast() throws IOException { return IOUtil.readUTF(this); }
    public StringRef readName() throws IOException { return StringRef.fromStream(this, names); }
    public String readNameString() throws IOException { return StringRef.stringFromStream(this, names); }
    public int readVarInt() throws IOException { return DataInputOutputUtil.readINT(this); }
}
