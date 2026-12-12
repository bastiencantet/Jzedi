package com.intellij.ui.components.fields;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.ui.Expandable;
import com.intellij.ui.components.JBTextField;
import java.awt.Color;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;

public class ExpandableTextField extends JBTextField implements Expandable {
    private JPopupMenu editorPopup;

    public ExpandableTextField() {
        getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK), "expandTextField");
        getActionMap().put("expandTextField", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { expand(); }
        });
    }

    protected JTextArea createTextArea(String text, boolean editable, Color background, Color foreground, Font font) {
        var area = new JTextArea(text, 5, Math.max(getColumns(), 24));
        area.setEditable(editable);
        area.setBackground(background);
        area.setForeground(foreground);
        area.setFont(font);
        return area;
    }

    @Override public void expand() {
        // A field projected through the bridge has no Swing popup surface.
        if (isExpanded() || !isEnabled() || !isShowing()) return;
        String original = getText();
        String expanded = String.join("\n", arguments(original));
        var area = createTextArea(expanded, isEditable(), getBackground(), getForeground(), getFont());
        var popup = new JPopupMenu();
        popup.add(new JScrollPane(area));
        var done = new JButton("Done");
        done.addActionListener(event -> collapse());
        popup.add(done);
        popup.addPropertyChangeListener("visible", event -> {
            if (!Boolean.FALSE.equals(event.getNewValue())) return;
            editorPopup = null;
            // Keep the original formatting when there is no edit and avoid overwriting newer text.
            if (isEditable() && original.equals(getText()) && !expanded.equals(area.getText())) {
                setText(String.join(" ", StringUtil.splitByLines(area.getText(), false)));
            }
        });
        editorPopup = popup;
        try {
            popup.show(this, 0, getHeight());
            area.requestFocusInWindow();
        } finally {
            if (!popup.isVisible()) editorPopup = null;
        }
    }

    @Override public boolean isExpanded() {
        return editorPopup != null && editorPopup.isVisible();
    }

    @Override public void collapse() {
        if (editorPopup != null) editorPopup.setVisible(false);
    }

    @Override public void setEnabled(boolean enabled) {
        if (!enabled) collapse();
        super.setEnabled(enabled);
    }

    @Override public void removeNotify() {
        collapse();
        super.removeNotify();
    }

    private static List<String> arguments(String text) {
        var arguments = new ArrayList<String>();
        var argument = new StringBuilder();
        boolean quoted = false;
        boolean escapedQuote = false;
        for (int i = 0; i < text.length(); i++) {
            char next = text.charAt(i);
            if (!quoted && Character.isWhitespace(next)) {
                if (!argument.isEmpty()) {
                    arguments.add(argument.toString());
                    argument.setLength(0);
                }
                continue;
            }
            if (next == '"' && !escapedQuote) quoted = !quoted;
            escapedQuote = next == '\\' && i + 1 < text.length() && text.charAt(i + 1) == '"';
            argument.append(next);
        }
        if (!argument.isEmpty()) arguments.add(argument.toString());
        return arguments;
    }
}
