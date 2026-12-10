package com.intellij.openapi.editor;

import java.awt.datatransfer.*;
import java.io.IOException;

public final class CaretStateTransferableData {
    public static final DataFlavor FLAVOR = new DataFlavor(CaretStateTransferableData.class, "Caret ranges");
    public final int[] startOffsets;
    public final int[] endOffsets;
    public CaretStateTransferableData(int[] start, int[] end) {
        if (start.length != end.length) throw new IllegalArgumentException("Unpaired caret offsets");
        startOffsets = start.clone();
        endOffsets = end.clone();
    }
    public static CaretStateTransferableData getFrom(Transferable source) {
        if (!source.isDataFlavorSupported(FLAVOR)) return null;
        try {
            Object value = source.getTransferData(FLAVOR);
            return value instanceof CaretStateTransferableData data ? data : null;
        } catch (IOException | UnsupportedFlavorException ignored) { return null; }
    }
}
