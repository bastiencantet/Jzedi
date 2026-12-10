package com.intellij.ide.plugins;

import com.intellij.openapi.util.ActionCallback;
import java.awt.CardLayout;
import java.awt.Component;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

public class MultiPanel extends JPanel {
    private final CardLayout cards = new CardLayout();
    private final Map<Object, String> pages = new LinkedHashMap<>();

    public MultiPanel() { setLayout(cards); }

    public JComponent create(Integer item) {
        throw new IllegalArgumentException("No panel for " + item);
    }

    public Component create(Object item) {
        return item instanceof Integer index ? create(index) : null;
    }

    public ActionCallback select(Object item, boolean now) {
        if (now && SwingUtilities.isEventDispatchThread()) return selectCard(item);
        var result = new ActionCallback();
        SwingUtilities.invokeLater(() -> {
            try {
                if (selectCard(item).isDone()) result.setDone();
                else result.setRejected();
            } catch (RuntimeException | LinkageError error) {
                result.setRejected();
                throw error;
            }
        });
        return result;
    }

    private ActionCallback selectCard(Object item) {
        String card = pages.get(item);
        if (card == null) {
            var component = create(item);
            if (component == null) return ActionCallback.REJECTED;
            card = "page-" + pages.size();
            pages.put(item, card);
            add(component, card);
        }
        cards.show(this, card);
        return ActionCallback.DONE;
    }
}
