package potpourri;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import java.util.Vector;
import javax.swing.*;

/** Captures a single live, initially unselected read-only combo box. */
record ActionDialogChoice(JComboBox<?> combo, ComboBoxModel<?> model, List<?> items, List<String> labels) {
    private static final int MAX_OPTIONS = 32;

    static ActionDialogChoice find(JComponent panel) {
        var controls = new ArrayList<JComboBox<?>>();
        collect(panel, controls, 0, new int[1]);
        return controls.size() == 1 ? capture(controls.get(0)) : null;
    }

    private static void collect(Component part, List<JComboBox<?>> controls, int depth, int[] visited) {
        if (part == null || !part.isVisible() || !part.isEnabled()) return;
        if (depth > 32 || ++visited[0] > 512) throw new IllegalArgumentException("Dialog too complex");
        if (part instanceof JComboBox<?> combo) {
            if (!combo.isEditable() && combo.getSelectedIndex() == -1
                    && combo.getItemCount() > 0 && combo.getItemCount() <= MAX_OPTIONS) controls.add(combo);
        } else if (part instanceof JSplitPane split) {
            collect(split.getLeftComponent(), controls, depth + 1, visited);
            collect(split.getRightComponent(), controls, depth + 1, visited);
        } else if (part instanceof JScrollPane scroll) {
            collect(scroll.getViewport().getView(), controls, depth + 1, visited);
        } else if (part instanceof JPanel || part instanceof Box) {
            for (var child : ((Container)part).getComponents()) collect(child, controls, depth + 1, visited);
        }
    }

    private static <T> ActionDialogChoice capture(JComboBox<T> combo) {
        var model = combo.getModel();
        var items = new Vector<T>(model.getSize());
        for (int i = 0; i < model.getSize(); i++) {
            T item = model.getElementAt(i);
            if (item == null) return null;
            items.add(item);
        }
        var context = new JList<T>(new Vector<>(items));
        context.setFont(combo.getFont());
        context.setForeground(combo.getForeground());
        context.setBackground(combo.getBackground());
        var labels = new ArrayList<String>(items.size());
        for (int i = 0; i < items.size(); i++) {
            var cell = combo.getRenderer().getListCellRendererComponent(context, items.get(i), i, false, false);
            var text = new StringBuilder();
            appendLabel(cell, text, 0);
            String label = text.toString().strip();
            if (label.isEmpty() || label.indexOf(0) >= 0
                    || label.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 512) return null;
            labels.add(label);
        }
        return new ActionDialogChoice(combo, model, List.copyOf(items), List.copyOf(labels));
    }

    private static void appendLabel(Component part, StringBuilder text, int depth) {
        if (part == null || depth > 16 || text.length() > 512) return;
        if (part instanceof JLabel label && label.getText() != null) {
            if (!text.isEmpty()) text.append(' ');
            text.append(label.getText());
        } else if (part instanceof JPanel panel) {
            for (var child : panel.getComponents()) appendLabel(child, text, depth + 1);
        }
    }

    void apply(JComponent panel, int index) {
        var current = new ArrayList<JComboBox<?>>();
        collect(panel, current, 0, new int[1]);
        if (current.size() != 1 || current.get(0) != combo || combo.getModel() != model
                || model.getSize() != items.size()) throw new IllegalStateException("Dialog choice is no longer available");
        for (int i = 0; i < items.size(); i++) {
            if (model.getElementAt(i) != items.get(i)) throw new IllegalStateException("Dialog choices changed");
        }
        var live = capture(combo);
        if (live == null || !labels.equals(live.labels()) || combo.getSelectedIndex() != -1)
            throw new IllegalStateException("Dialog choices changed");
        combo.setSelectedIndex(index);
        if (combo.getSelectedItem() != items.get(index)) throw new IllegalStateException("Dialog selection did not take effect");
    }
}
