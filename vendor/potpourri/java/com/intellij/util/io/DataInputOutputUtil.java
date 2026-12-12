package com.intellij.util.io;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

public final class DataInputOutputUtil {
    private DataInputOutputUtil() {}

    public static void writeINT(DataOutput output, int value) throws IOException {
        if (value >= 0 && value < 192) {
            output.writeByte(value);
            return;
        }
        output.writeByte(192 | (value & 63));
        int bits = value >>> 6;
        while (bits >= 128) {
            output.writeByte(128 | (bits & 127));
            bits >>>= 7;
        }
        output.writeByte(bits);
    }

    public static int readINT(DataInput input) throws IOException {
        int first = input.readUnsignedByte();
        if (first < 192) return first;
        int value = first & 63;
        for (int shift = 6; shift <= 27; shift += 7) {
            int next = input.readUnsignedByte();
            if (shift == 27 && next > 31) throw new IOException("Malformed compact integer");
            value |= (next & 127) << shift;
            if (next < 128) return value;
        }
        throw new IOException("Malformed compact integer");
    }
}
