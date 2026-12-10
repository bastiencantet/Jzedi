package potpourri;

import java.awt.Component;
import java.awt.Container;
import javax.swing.*;
import javax.swing.text.JTextComponent;

final class DialogPreview {
    private final StringBuilder content = new StringBuilder();
    private int visited;

    static String describe(String title, JComponent center) {
        var preview = new DialogPreview();
        preview.line(title);
        preview.visit(center, 0);
        return preview.content.toString();
    }

    private void line(String value) {
        if (value == null || value.isBlank()) return;
        if (content.length() + value.length() > 8192) throw new IllegalArgumentException("Dialog too large");
        if (!content.isEmpty()) content.append('\n');
        content.append(value);
    }

    private void visit(Component component, int depth) {
        if (component == null || !component.isVisible()) return;
        if (depth > 32 || ++visited > 512) throw new IllegalArgumentException("Dialog too complex");
        if (component instanceof JPasswordField)
            throw new UnsupportedOperationException("Password dialogs are unavailable");
        if (component instanceof JComponent c && c.getBorder() instanceof javax.swing.border.TitledBorder border)
            line(border.getTitle());
        if (component instanceof JLabel label) line(label.getText());
        else if (component instanceof JToggleButton toggle)
            line((toggle.isSelected() ? "[x] " : "[ ] ") + toggle.getText());
        else if (component instanceof JButton button) {
            String name = button.getText();
            if (name == null || name.isBlank()) name = button.getToolTipText();
            if (name == null || name.isBlank()) name = "Button";
            line("[Preview only] " + name);
        }
        else if (component instanceof JComboBox<?> combo)
            line(String.valueOf(combo.isEditable() ? combo.getEditor().getItem() : combo.getSelectedItem()));
        else if (component instanceof JTextComponent text) line(text.getText());
        else if (component instanceof JSpinner spinner) line(String.valueOf(spinner.getValue()));
        else if (component instanceof JScrollPane scroll) visit(scroll.getViewport().getView(), depth + 1);
        else if (component instanceof JPanel || component instanceof Box || component instanceof JToolBar) {
            for (var child : ((Container)component).getComponents()) visit(child, depth + 1);
        } else if (!(component instanceof JSeparator || component instanceof com.intellij.uiDesigner.core.Spacer
                     || component instanceof Box.Filler))
            throw new UnsupportedOperationException("Unsupported dialog control: " + component.getClass().getName());
    }
}
