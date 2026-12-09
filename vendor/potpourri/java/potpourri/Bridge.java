package potpourri;

import com.intellij.openapi.actionSystem.*;
import java.awt.Component;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.swing.*;

public final class Bridge {
    private static DataOutputStream output;
    private static boolean shown;
    private static int rows, bytes;

    static String string(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > 1048576) throw new IOException("Invalid input length");
        byte[] data = new byte[length];
        input.readFully(data);
        return new String(data, StandardCharsets.UTF_8);
    }

    private static void row(int kind, String value) {
        byte[] data = String.valueOf(value).getBytes(StandardCharsets.UTF_8);
        if (++rows > 512 || (bytes += data.length) > 262144)
            throw new IllegalArgumentException("Plugin output exceeds the display limit");
        try {
            output.writeByte(kind);
            output.writeInt(data.length);
            output.write(data);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void info(String title, String message) {
        begin(title);
        row(1, message);
    }

    private static void begin(String title) {
        if (shown) throw new UnsupportedOperationException("Only one dialog per action is supported");
        shown = true;
        row(0, title);
    }

    public static void show(String title, JComponent panel) {
        begin(title);
        render(panel);
    }

    private static void render(Component component) {
        if (component instanceof JLabel label) row(1, label.getText());
        else if (component instanceof JTextArea text && !text.isEditable()) row(1, text.getText());
        else if (component instanceof JSeparator) row(3, "");
        else if (component instanceof JScrollPane scroll) render(scroll.getViewport().getView());
        else if (component instanceof JList<?> list) {
            for (int i = 0; i < list.getModel().getSize(); i++)
                row(2, String.valueOf(list.getModel().getElementAt(i)));
        } else if (component instanceof JPanel || component instanceof Box) {
            for (Component child : ((java.awt.Container) component).getComponents()) render(child);
        } else throw new UnsupportedOperationException("Unsupported Swing control: " +
                (component == null ? "null" : component.getClass().getName()));
    }

    public static void main(String[] args) throws Exception {
        output = new DataOutputStream(new BufferedOutputStream(System.out));
        System.setOut(System.err);
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(System.in))) {
            if (input.readInt() != 0x4a5a0001) throw new IOException("Wrong protocol version");
            String project = string(input);
            int caret = input.readInt();
            Snapshot file = Snapshot.read(input);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    var action = Class.forName(args[0]).asSubclass(AnAction.class).getConstructor().newInstance();
                    action.actionPerformed(new AnActionEvent(file, () -> project, caret));
                } catch (ReflectiveOperationException error) {
                    throw new IllegalArgumentException(error);
                }
            });
            if (!shown) throw new UnsupportedOperationException("Action produced no supported dialog");
            output.writeByte(255);
        } catch (Throwable failure) {
            while (failure.getCause() != null && failure.getCause() != failure) failure = failure.getCause();
            row(4, failure.toString());
        }
        output.flush();
        System.exit(0);
    }
}
