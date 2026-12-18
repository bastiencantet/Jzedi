package com.intellij.util.io;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

public abstract class InlineKeyDescriptor<T> implements KeyDescriptor<T> {
    public abstract T fromInt(int value);
    public abstract int toInt(T value);
    protected boolean isCompactFormat() { return false; }
    @Override public final int getHashCode(T value) { return toInt(value); }
    @Override public final boolean isEqual(T left, T right) { return toInt(left) == toInt(right); }
    @Override public final void save(DataOutput output, T value) throws IOException {
        if (isCompactFormat()) DataInputOutputUtil.writeINT(output, toInt(value));
        else output.writeInt(toInt(value));
    }
    @Override public final T read(DataInput input) throws IOException {
        return fromInt(isCompactFormat() ? DataInputOutputUtil.readINT(input) : input.readInt());
    }
}
