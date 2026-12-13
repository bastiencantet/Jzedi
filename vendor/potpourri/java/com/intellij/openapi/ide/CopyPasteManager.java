package com.intellij.openapi.ide;

import java.awt.datatransfer.*;
import java.io.IOException;
import java.util.Objects;

/** Process-local transfer only. Never consult the desktop clipboard. */
public abstract class CopyPasteManager {
    private static final CopyPasteManager INSTANCE = new CopyPasteManager() {};
    private volatile Transferable contents;

    public static CopyPasteManager getInstance() { return INSTANCE; }
    public Transferable getContents() { return contents; }
    public void setContents(Transferable value) {
        contents = Objects.requireNonNull(value);
        com.intellij.openapi.application.ServiceActionExecution.clipboardWritten(value);
    }
    public boolean areDataFlavorsAvailable(DataFlavor... flavors) {
        Transferable value = contents;
        if (value != null)
            for (DataFlavor flavor : flavors) if (value.isDataFlavorSupported(flavor)) return true;
        return false;
    }
    @SuppressWarnings("unchecked")
    public <T> T getContents(DataFlavor flavor) {
        Transferable value = contents;
        if (value == null || !value.isDataFlavorSupported(flavor)) return null;
        try { return (T) value.getTransferData(flavor); }
        catch (IOException | UnsupportedFlavorException ignored) { return null; }
    }
}
