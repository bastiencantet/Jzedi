package com.intellij.remoteServer.impl.runtime.log;

import com.intellij.execution.impl.ConsoleViewImpl;
import com.intellij.execution.ui.ConsoleViewContentType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JComponent;

public abstract class CloudTerminalProvider {
    private static final Logger LOG = Logger.getInstance(CloudTerminalProvider.class);
    private static final CloudTerminalProvider INSTANCE = new CloudTerminalProvider() {
        @Override public boolean isTtySupported() { return false; }

        @Override public TerminalHandlerBase createTerminal(String title, Project project,
                                                            InputStream input, OutputStream output) {
            return new StreamConsole(title, project, input, output);
        }
    };

    public static CloudTerminalProvider getInstance() { return INSTANCE; }
    public abstract boolean isTtySupported();
    public abstract TerminalHandlerBase createTerminal(String title, Project project, InputStream input,
                                                       OutputStream output);

    private static final class StreamConsole extends TerminalHandlerBase {
        private final ConsoleViewImpl console;
        private final InputStream input;
        private final OutputStream output;
        private final AtomicBoolean closed = new AtomicBoolean();

        StreamConsole(String title, Project project, InputStream input, OutputStream output) {
            super(title);
            this.input = Objects.requireNonNull(input);
            this.output = output;
            console = new ConsoleViewImpl(project, true);
            ApplicationManager.getApplication().executeOnPooledThread(this::read);
        }

        private void read() {
            try (var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
                char[] chunk = new char[2048];
                int count;
                while (!closed.get() && (count = reader.read(chunk)) != -1) {
                    console.print(new String(chunk, 0, count), ConsoleViewContentType.NORMAL_OUTPUT);
                }
            } catch (IOException failure) {
                if (!closed.get()) console.print(failure.toString(), ConsoleViewContentType.ERROR_OUTPUT);
            }
        }

        @Override public JComponent getComponent() { return console.getComponent(); }
        @Override public boolean isClosed() { return closed.get(); }
        @Override public void close() {
            if (!closed.compareAndSet(false, true)) return;
            console.dispose();
            try { input.close(); }
            catch (IOException failure) { LOG.warn(failure.toString()); }
            if (output != null) {
                try { output.close(); }
                catch (IOException failure) { LOG.warn(failure.toString()); }
            }
        }
    }
}
