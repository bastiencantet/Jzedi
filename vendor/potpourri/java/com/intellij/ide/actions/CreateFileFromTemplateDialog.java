package com.intellij.ide.actions;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import java.awt.GridLayout;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Objects;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;

/** Dialog configuration used by template actions. */
public final class CreateFileFromTemplateDialog {
    private CreateFileFromTemplateDialog() {}

    public interface Builder {
        Builder setTitle(String title);
        Builder setDefaultText(String text);
        Builder addKind(String label, Icon icon, String templateName);
    }

    record Selection(String name, String template) {}

    static final class Configuration implements Builder {
        private record Kind(String label, Icon icon, String template) {}

        private final ArrayList<Kind> kinds = new ArrayList<>();
        private String title = "New File";
        private String defaultText = "";

        @Override public Builder setTitle(String value) {
            title = Objects.requireNonNull(value);
            return this;
        }

        @Override public Builder setDefaultText(String value) {
            defaultText = Objects.requireNonNull(value);
            return this;
        }

        @Override public Builder addKind(String label, Icon icon, String templateName) {
            kinds.add(new Kind(Objects.requireNonNull(label), icon, Objects.requireNonNull(templateName)));
            return this;
        }

        Selection choose(Project project) {
            if (kinds.isEmpty() || project.isDisposed()) return null;

            var name = new JTextField(defaultText);
            name.getAccessibleContext().setAccessibleName("Name");
            var templates = new JComboBox<>(kinds.toArray(Kind[]::new));
            templates.setRenderer(new DefaultListCellRenderer() {
                @Override public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list,
                        Object value, int index, boolean selected, boolean focused) {
                    var kind = (Kind)value;
                    super.getListCellRendererComponent(list, kind == null ? "" : kind.label(), index, selected, focused);
                    setIcon(kind == null ? null : kind.icon());
                    return this;
                }
            });
            var panel = new JPanel(new GridLayout(0, 1));
            var label = new JLabel("Name");
            label.setLabelFor(name);
            panel.add(label);
            panel.add(name);
            panel.add(templates);

            var dialog = new DialogWrapper(project) {
                { init(); }

                @Override protected JComponent createCenterPanel() { return panel; }
                @Override public boolean isOKActionEnabled() {
                    return templates.getSelectedIndex() >= 0 && validName(name.getText()) && !project.isDisposed();
                }
            };
            dialog.setTitle(title);
            dialog.setOKButtonText("Create");
            if (!dialog.showAndGet()) return null;
            return new Selection(name.getText().strip(), templates.getItemAt(templates.getSelectedIndex()).template());
        }

        private static boolean validName(String input) {
            String name = input.strip();
            return !name.isEmpty() && !name.equals(".") && !name.equals("..")
                    && name.getBytes(StandardCharsets.UTF_8).length <= 255
                    && name.chars().noneMatch(character -> Character.isISOControl(character)
                        || character == '/' || character == '\\' || character == ':');
        }
    }
}
