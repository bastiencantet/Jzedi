package com.intellij.ui.components;

import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

public class JBOptionButton extends JButton {
    private final List<JButton> choices = new ArrayList<>();
    private boolean separator = true;
    private boolean optionsOpen;

    public JBOptionButton(Action action, Action[] options) {
        super(action);
        setOptions(options);
    }

    public void setOptions(Action[] actions) {
        choices.clear();
        if (actions != null) {
            for (var option : actions) {
                if (option == null) continue;
                var button = new JButton(option);
                button.addActionListener(event -> optionsOpen = false);
                choices.add(button);
            }
        }
        optionsOpen = false;
    }

    public void setAddSeparator(boolean separator) { this.separator = separator; }
    public boolean hasSeparator() { return separator; }
    public boolean hasOptions() { return !choices.isEmpty(); }
    public boolean areOptionsOpen() { return optionsOpen; }
    public List<JButton> getOptionButtons() { return List.copyOf(choices); }

    public void toggleOptions() {
        if (isEnabled() && hasOptions()) optionsOpen = !optionsOpen;
    }

    @Override public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (!enabled) optionsOpen = false;
    }
}
