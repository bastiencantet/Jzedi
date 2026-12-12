package com.intellij.util.io;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

public class EnumeratorStringDescriptor implements KeyDescriptor<String> {
    public static final EnumeratorStringDescriptor INSTANCE = new EnumeratorStringDescriptor();

    public int getHashCode(String value) { return value.hashCode(); }
    public boolean isEqual(String left, String right) { return left.equals(right); }
    public void save(DataOutput output, String value) throws IOException { IOUtil.writeUTF(output, value); }
    public String read(DataInput input) throws IOException { return IOUtil.readUTF(input); }
}
