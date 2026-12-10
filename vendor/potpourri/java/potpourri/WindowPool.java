package potpourri;

import javax.swing.SwingUtilities;
import java.io.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

/** One Swing event thread, with a separate loader and component tree per window. */
public final class WindowPool {
    private final HashMap<Long, WindowPool.Entry> windows = new HashMap<>();

    private static final class Entry implements Closeable {
        final URLClassLoader loader;
        final WindowHost host;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        private static String[] providers(DataInputStream input) throws IOException {
            int count = input.readInt();
            if (count < 0 || count > 64) throw new IOException("Invalid provider count");
            String[] classes = new String[count];
            for (int i = 0; i < count; i++) classes[i] = Bridge.string(input);
            return classes;
        }

        Entry(DataInputStream input) throws IOException {
            String project = Bridge.string(input);
            String name = Bridge.string(input);
            String[] services = providers(input);
            String[] servers = providers(input);
            int pairs = input.readInt();
            if (pairs < 0 || pairs > 512) throw new IOException("Invalid extension count");
            String[][] extensions = new String[pairs][2];
            for (String[] pair : extensions) {
                pair[0] = Bridge.string(input);
                pair[1] = Bridge.string(input);
            }
            int count = input.readInt();
            if (count < 1 || count > 128) throw new IOException("Invalid library count");
            URL[] urls = new URL[count];
            for (int i = 0; i < count; i++) urls[i] = new File(Bridge.string(input)).toURI().toURL();
            loader = new URLClassLoader(urls, WindowPool.class.getClassLoader());
            host = new WindowHost(name, () -> project, new DataOutputStream(bytes));
            host.services = services;
            host.servers = servers;
            for (String[] pair : extensions) {
                if (pair[0].startsWith("@registryKey:") || pair[0].startsWith("@advancedSetting:") || pair[0].startsWith("@applicationService:") || pair[0].startsWith("@projectService:")) {
                    com.intellij.openapi.application.ApplicationManager.bindService(loader, pair[0], pair[1]);
                } else {
                    com.intellij.openapi.extensions.ExtensionPointName.declare(loader, pair[0], pair[1]);
                }
            }
        }

        byte[] render(int index, String factory) throws Exception {
            bytes.reset();
            SwingUtilities.invokeAndWait(() -> {
                Thread thread = Thread.currentThread();
                ClassLoader previous = thread.getContextClassLoader();
                try {
                    thread.setContextClassLoader(loader);
                    host.frame(index, factory);
                } finally {
                    thread.setContextClassLoader(previous);
                }
            });
            return bytes.toByteArray();
        }

        public void close() throws IOException {
            Thread thread = Thread.currentThread();
            ClassLoader previous = thread.getContextClassLoader();
            thread.setContextClassLoader(loader);
            try {
                try { com.intellij.openapi.application.ApplicationManager.release(loader); }
                finally { com.intellij.openapi.util.Disposer.release(loader); }
            }
            finally {
                thread.setContextClassLoader(previous);
                com.intellij.openapi.extensions.ExtensionPointName.release(loader);
                loader.close();
            }
        }
    }

    private byte[] handle(DataInputStream input, long key, int event) throws Exception {
        if (event == -2) {
            Entry removed = windows.remove(key);
            if (removed != null) removed.close();
            return new byte[0];
        }
        if (event == -1) {
            String factory = Bridge.string(input);
            Entry entry = new Entry(input);
            try {
                byte[] frame = entry.render(-1, factory);
                windows.put(key, entry);
                return frame;
            } catch (Throwable failure) {
                entry.close();
                throw failure;
            }
        }
        Entry entry = windows.get(key);
        if (entry == null) throw new IOException("Unknown window");
        return entry.render(event, null);
    }

    public static void main(String[] args) throws Exception {
        var pool = new WindowPool();
        var out = new DataOutputStream(new BufferedOutputStream(System.out));
        System.setOut(System.err);
        var input = new DataInputStream(new BufferedInputStream(System.in));
        try {
            while (true) {
                long key = input.readLong();
                int event = input.readInt();
                byte[] frame;
                try {
                    frame = pool.handle(input, key, event);
                } catch (Throwable failure) {
                    for (int i = 0; i < 16 && failure.getCause() != null; i++) failure = failure.getCause();
                    byte[] message = failure.toString().getBytes(StandardCharsets.UTF_8);
                    int length = Math.min(message.length, 4096);
                    var bytes = new ByteArrayOutputStream();
                    var error = new DataOutputStream(bytes);
                    error.writeByte(4);
                    error.writeInt(length);
                    error.write(message, 0, length);
                    frame = bytes.toByteArray();
                }
                out.writeInt(frame.length);
                out.write(frame);
                out.flush();
            }
        } catch (EOFException closed) {
            System.exit(0);
        }
    }
}
