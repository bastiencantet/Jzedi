package com.intellij.openapi.ide;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ServiceActionExecution;
import java.awt.datatransfer.*;
import java.io.IOException;
import java.util.Objects;
import potpourri.WindowPool;

/** Clipboard storage within the caller's application. Never consults the desktop clipboard. */
public abstract class CopyPasteManager {
    private static final CopyPasteManager INSTANCE = new CopyPasteManager() {};

    private static final class Contents implements Disposable {
        private Transferable value;
        private boolean disposed;

        synchronized Transferable get() { return value; }

        synchronized boolean store(Transferable value) {
            if (disposed) return false;
            this.value = value;
            return true;
        }

        @Override public synchronized void dispose() {
            disposed = true;
            value = null;
        }
    }

    private static Contents localContents(boolean create) {
        var loader = WindowPool.pluginCallerLoader();
        if (WindowPool.isWindowDisposed(loader)) return null;
        try {
            var application = ApplicationManager.getApplication();
            return create
                    ? application.getService(Contents.class)
                    : application.getServiceIfCreated(Contents.class);
        } catch (RuntimeException failure) {
            if (WindowPool.isWindowDisposed(loader)) return null;
            throw failure;
        }
    }

    public static CopyPasteManager getInstance() { return INSTANCE; }
    public Transferable getContents() {
        var contents = localContents(false);
        return contents == null ? null : contents.get();
    }
    public void setContents(Transferable value) {
        Objects.requireNonNull(value);
        var contents = localContents(true);
        if (contents != null && contents.store(value))
            ServiceActionExecution.clipboardWritten(value);
    }
    public boolean areDataFlavorsAvailable(DataFlavor... flavors) {
        Transferable value = getContents();
        if (value != null)
            for (DataFlavor flavor : flavors) if (value.isDataFlavorSupported(flavor)) return true;
        return false;
    }
    @SuppressWarnings("unchecked")
    public <T> T getContents(DataFlavor flavor) {
        Transferable value = getContents();
        if (value == null || !value.isDataFlavorSupported(flavor)) return null;
        try { return (T) value.getTransferData(flavor); }
        catch (IOException | UnsupportedFlavorException ignored) { return null; }
    }
}
