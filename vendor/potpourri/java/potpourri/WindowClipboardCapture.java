package potpourri;

import com.intellij.openapi.project.Project;
import com.intellij.util.ui.UiScopeKt.Projection;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** One projected action's outgoing text. The worker never reads the desktop clipboard. */
public final class WindowClipboardCapture {
    static final int RECORD = 25;
    private static final int LIMIT = 16 * 1024;

    private Project project;
    private Projection projection;
    private BooleanSupplier selection;
    private Runnable changed;
    private boolean finished;
    private Write latest;

    private static final class Write {
        byte[] text;
        boolean succeeded;
    }

    WindowClipboardCapture(Project project, Projection projection, BooleanSupplier selection, Runnable changed) {
        this.project = project;
        this.projection = projection;
        this.selection = selection;
        this.changed = changed;
    }

    public void write(Project source, Projection sourceProjection, Transferable value,
                      Consumer<Consumer<Boolean>> writerCompletion) {
        Write write;
        synchronized (this) {
            if (source != project || sourceProjection != projection || finished || !isCurrent()) return;
            write = new Write();
            latest = write;
        }
        byte[] text = text(value);
        if (text == null) return;
        synchronized (this) {
            if (latest != write || finished || !isCurrent()) return;
            write.text = text;
        }
        writerCompletion.accept(success -> complete(write, success));
    }

    private static byte[] text(Transferable source) {
        try {
            if (!source.isDataFlavorSupported(DataFlavor.stringFlavor)
                    || !(source.getTransferData(DataFlavor.stringFlavor) instanceof String text)
                    || text.length() > LIMIT || !StandardCharsets.UTF_8.newEncoder().canEncode(text))
                return null;
            byte[] data = text.getBytes(StandardCharsets.UTF_8);
            return data.length <= LIMIT ? data : null;
        } catch (IOException | UnsupportedFlavorException | RuntimeException ignored) {
            return null;
        }
    }

    private synchronized void complete(Write write, boolean success) {
        if (latest != write || !isCurrent()) return;
        if (!success) {
            latest = null;
            if (finished) cancel();
            return;
        }
        write.succeeded = true;
        if (finished) changed.run();
    }

    public synchronized void finish(boolean success) {
        finished = true;
        if (!success || !isCurrent() || latest == null || latest.text == null) {
            cancel();
        } else if (latest.succeeded) {
            changed.run();
        }
    }

    synchronized void cancel() {
        project = null;
        projection = null;
        selection = null;
        changed = null;
        latest = null;
    }

    private boolean isCurrent() {
        return project != null && !project.isDisposed() && selection.getAsBoolean();
    }

    synchronized byte[] take() {
        if (!isCurrent()) cancel();
        if (!finished || latest == null || !latest.succeeded) return null;
        var text = latest.text;
        cancel();
        return text;
    }
}
