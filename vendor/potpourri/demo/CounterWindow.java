package demo;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.*;
import com.intellij.ui.content.ContentFactory;
import javax.swing.*;

public final class CounterWindow implements ToolWindowFactory, com.intellij.openapi.project.DumbAware {
    public void createToolWindowContent(Project project, ToolWindow window) {
        var panel = new JPanel();
        var label = new JLabel("Count 0");
        var add = new JButton("Increment");
        var reset = new JButton("Reset");
        int[] count = {0};
        reset.setEnabled(false);
        add.addActionListener(event -> {
            label.setText("Count " + ++count[0]);
            reset.setEnabled(true);
        });
        reset.addActionListener(event -> {
            count[0] = 0;
            label.setText("Count 0");
            reset.setEnabled(false);
        });
        panel.add(label);
        panel.add(add);
        panel.add(reset);
        var factory = ContentFactory.getInstance();
        var counter = factory.createContent(new com.intellij.ui.components.JBScrollPane(panel), project.getName(), false);
        var key = com.intellij.openapi.util.Key.<String>create("description");
        counter.putUserData(key, "Java callbacks update the counter without restarting the JVM.");
        window.getContentManager().addContent(counter);
        window.getContentManager().addContent(factory.createContent(new JLabel(counter.getUserData(key)), "About", false));
        if (project.getBasePath() != null) {
            var root = com.intellij.openapi.vfs.LocalFileSystem.getInstance().findFileByPath(project.getBasePath());
            var fixture = root == null ? null : root.findFileByRelativePath("config/scope.txt");
            if (fixture != null) {
                try {
                    var marker = new String(fixture.contentsToByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                    window.getContentManager().addContent(factory.createContent(new JLabel(marker), "Project Root", false));
                } catch (java.io.IOException failure) {
                    throw new java.io.UncheckedIOException(failure);
                }
            }
        }
    }
}
