package potpourri;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.*;
import java.util.function.Supplier;
import com.intellij.ui.content.*;
import java.awt.Component;
import java.awt.Container;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import javax.swing.*;

public final class WindowHost implements ToolWindow {
    String[] services = {}, servers = {};
    private final String id;
    private final Project project;
    private final ArrayList<Content> contents = new ArrayList<>();
    private final ArrayList<AbstractButton> buttons = new ArrayList<>();
    private final DataOutputStream out;
    private int rows;
    private int bytes;

    WindowHost(String id, Project project, DataOutputStream out) {
        this.id = id;
        stripeTitle = () -> id;
        this.project = project;
        this.out = out;
    }
    public String getId() { return id; }
    private final JPanel component = new JPanel(new java.awt.BorderLayout());
    private volatile String title = "";
    public JComponent getComponent() { return component; }
    public String getTitle() { return title; }
    public void setTitle(String value) { title = java.util.Objects.requireNonNull(value); }
    private volatile Supplier<String> stripeTitle;
    private volatile Supplier<String> shortTitle;
    private volatile String helpId;
    public String getStripeTitle() { return stripeTitle.get(); }
    public Supplier<String> getStripeTitleProvider() { return stripeTitle; }
    public void setStripeTitle(String title) {
        java.util.Objects.requireNonNull(title);
        stripeTitle = () -> title;
    }
    public void setStripeTitleProvider(Supplier<String> provider) {
        stripeTitle = java.util.Objects.requireNonNull(provider);
    }
    public Supplier<String> getStripeShortTitleProvider() { return shortTitle; }
    public void setStripeShortTitleProvider(Supplier<String> provider) {
        shortTitle = java.util.Objects.requireNonNull(provider);
    }
    public void setHelpId(String value) { helpId = java.util.Objects.requireNonNull(value); }
    public String getHelpId() { return helpId; }
    public Project getProject() { return project; }
    private boolean available = true, visible = true, stripe = true, active;
    public boolean isAvailable() { return available; }
    public boolean isVisible() { return visible; }
    public boolean isActive() { return active; }
    public boolean isShowStripeButton() { return stripe; }
    public void setShowStripeButton(boolean show) { stripe = show; }
    public void setAvailable(boolean value) {
        available = value;
        if (!value) hide(null);
    }
    public void show(Runnable callback) {
        visible = available;
        if (callback != null) callback.run();
    }
    public void hide(Runnable callback) {
        visible = active = false;
        if (callback != null) callback.run();
    }
    public void activate(Runnable callback) {
        active = available;
        show(callback);
    }
    private final ContentManager manager = new ContentManager() {
        private Content selected;
        public void addContent(Content content) {
            if (contents.contains(content)) throw new IllegalArgumentException("Content already added");
            contents.add(java.util.Objects.requireNonNull(content));
            if (selected == null) setSelectedContent(content);
        }
        public Content[] getContents() { return contents.toArray(Content[]::new); }
        public int getContentCount() { return contents.size(); }
        public Content getContent(int index) { return contents.get(index); }
        public Content getSelectedContent() { return selected; }
        public void setSelectedContent(Content content) {
            if (!contents.contains(content)) throw new IllegalArgumentException("Unknown window content");
            if (selected == content) return;
            if (selected != null) component.remove(selected.getComponent());
            selected = content;
            component.add(content.getComponent(), java.awt.BorderLayout.CENTER);
            component.revalidate();
            component.repaint();
        }
    };
    public ContentManager getContentManager() { return manager; }

    private void write(int type, String text) throws IOException {
        byte[] value = (text == null ? "" : text).getBytes(StandardCharsets.UTF_8);
        if (++rows > 512 || (bytes += value.length) > 262144)
            throw new IOException("Window exceeds display limits");
        out.writeByte(type);
        out.writeInt(value.length);
        out.write(value);
    }

    private void render(Component c, int depth) throws IOException {
        if (depth > 32) throw new IOException("Too many nested controls");
        if (c == null || !c.isVisible()) return;
        if (c instanceof com.intellij.uiDesigner.core.Spacer) return;
        if (c instanceof JComponent component &&
            component.getClientProperty(ServicesWindow.Row.class) instanceof ServicesWindow.Row row) {
            String label = c instanceof JLabel text ? text.getText() : "";
            int flags = 0;
            if (c instanceof AbstractButton button) {
                buttons.add(button);
                label = button.getText();
                if (button.isSelected()) flags |= 1;
                if (Boolean.TRUE.equals(button.getClientProperty("expanded"))) flags |= 2;
            }
            write(8 + row.role().ordinal(), "" + (char)row.depth() + (char)flags + (label == null ? "" : label));
        } else if (c instanceof JLabel label) write(1, label.getText());
        else if (c instanceof JTextArea text && !text.isEditable()) write(1, text.getText());
        else if (c instanceof JSeparator) write(3, "");
        else if (c instanceof AbstractButton button) {
            buttons.add(button);
            write(button.isEnabled() ? 5 : 6, button.getText());
        } else if (c instanceof JScrollPane scroll) render(scroll.getViewport().getView(), depth + 1);
        else if (c instanceof JList<?> list) {
            for (int i=0; i<list.getModel().getSize(); i++)
                write(2, String.valueOf(list.getModel().getElementAt(i)));
        } else if (c instanceof JPanel || c instanceof Box || c instanceof JToolBar) {
            if (c instanceof com.intellij.openapi.actionSystem.ActionToolbar toolbar) toolbar.updateActionsImmediately();
            for (Component child : ((Container)c).getComponents()) render(child, depth + 1);
        } else write(7, c.getClass().getSimpleName());
    }

    void frame(int event, String factoryClass) {
        try {
            if (event == -1) {
                com.intellij.openapi.actionSystem.ActionManager.getInstance()
                    .attachWindowLoader(Thread.currentThread().getContextClassLoader());
                ToolWindowManager.getInstance(project).attachWindow(this);
                var factory = Class.forName(factoryClass, true, Thread.currentThread().getContextClassLoader()).asSubclass(ToolWindowFactory.class)
                    .getConstructor().newInstance();
                factory.init(this);
                factory.createToolWindowContent(project, this);
            } else {
                var button = buttons.get(event % 512);
                if (!button.isEnabled()) throw new IllegalStateException("Disabled control");
                if (event < 512) button.doClick(0);
                else {
                    Object action = button.getClientProperty(event < 1024 ? "select" : "activate");
                    if (!(action instanceof Runnable handler)) throw new IllegalStateException("Unsupported service action");
                    handler.run();
                }
            }
            if (contents.isEmpty()) throw new IllegalStateException("No window content");
            buttons.clear();
            rows = bytes = 0;
            for (Content content : contents) {
                write(0, content.getDisplayName());
                render(content.getComponent(), 0);
            }
            out.writeByte(255);
            out.flush();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public static void main(String[] args) throws Exception {
        var out = new DataOutputStream(new BufferedOutputStream(System.out));
        System.setOut(System.err);
        var input = new DataInputStream(System.in);
        try {
            String project = Bridge.string(input);
            var host = new WindowHost(Bridge.string(input), () -> project, out);
            SwingUtilities.invokeAndWait(() -> host.frame(-1, args[0]));
            while (true) {
                int index = input.readInt();
                if (index < 0) break;
                SwingUtilities.invokeAndWait(() -> host.frame(index, args[0]));
            }
        } catch (EOFException closed) {
            // The editor closed the panel.
        } catch (Throwable failure) {
            for (int i=0; i<16 && failure.getCause()!=null; i++) failure=failure.getCause();
            byte[] data = failure.toString().getBytes(StandardCharsets.UTF_8);
            out.writeByte(4);
            out.writeInt(Math.min(data.length,4096));
            out.write(data,0,Math.min(data.length,4096));
            out.flush();
        }
        System.exit(0);
    }
}
