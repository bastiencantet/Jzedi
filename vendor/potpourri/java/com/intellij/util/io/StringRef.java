package com.intellij.util.io;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Objects;

/** An immutable name resolved against the stream's string table. */
public final class StringRef {
    public static final StringRef[] EMPTY_ARRAY = new StringRef[0];
    private final String value;

    private StringRef(String value) { this.value = Objects.requireNonNull(value); }

    public String getString() { return value; }
    public int length() { return value.length(); }
    @Override public String toString() { return value; }
    @Override public int hashCode() { return value.hashCode(); }

    @Override public boolean equals(Object other) {
        return other instanceof StringRef reference && value.equals(reference.value);
    }

    public static String toString(StringRef reference) { return reference == null ? null : reference.value; }
    public static StringRef fromString(String value) { return value == null ? null : new StringRef(value); }
    public static StringRef fromNullableString(String value) { return fromString(value); }
    public static StringRef[] createArray(int count) { return count == 0 ? EMPTY_ARRAY : new StringRef[count]; }

    public void writeTo(DataOutput output, AbstractStringEnumerator table) throws IOException {
        int id = table.enumerate(value);
        if (id <= DataEnumerator.NULL_ID) throw new IOException("Invalid enumerated name ID: " + id);
        DataInputOutputUtil.writeINT(output, id);
    }

    public static StringRef fromStream(DataInput input, AbstractStringEnumerator table) throws IOException {
        return fromString(stringFromStream(input, table));
    }

    public static String stringFromStream(DataInput input, AbstractStringEnumerator table) throws IOException {
        int id = DataInputOutputUtil.readINT(input);
        if (id == DataEnumerator.NULL_ID) return null;
        if (id < 0) throw new IOException("Invalid name ID: " + id);
        String value = table.valueOf(id);
        if (value == null) throw new IOException("Unknown name ID: " + id);
        return value;
    }
}
