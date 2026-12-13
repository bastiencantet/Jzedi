package com.intellij.ui;

import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import javax.swing.ComboBoxModel;
import javax.swing.JComboBox;

/** Type-to-select support for a Swing combo box model. */
public class ComboboxSpeedSearch {
    private static final long QUERY_TIMEOUT = TimeUnit.MILLISECONDS.toNanos(1200);
    private final JComboBox<?> component;
    private String query = "";
    private long lastKeyTime;
    private boolean installed;

    public ComboboxSpeedSearch(JComboBox<?> component) {
        this(component, null);
        setupListeners();
    }

    public ComboboxSpeedSearch(JComboBox<?> component, Void deferred) {
        this.component = Objects.requireNonNull(component);
    }

    public static ComboboxSpeedSearch installOn(JComboBox<?> component) {
        return new ComboboxSpeedSearch(component);
    }

    public static <T> void installSpeedSearch(JComboBox<T> component, Function<? super T, String> text) {
        Objects.requireNonNull(text);
        var search = new ComboboxSpeedSearch(component, null) {
            @Override protected String getElementText(Object item) {
                @SuppressWarnings("unchecked") T value = (T)item;
                return text.apply(value);
            }
        };
        search.setupListeners();
    }

    public void setupListeners() {
        if (installed) return;
        installed = true;
        component.setKeySelectionManager(this::selectionForKey);
        component.addFocusListener(new FocusAdapter() {
            @Override public void focusLost(FocusEvent event) { query = ""; }
        });
        component.addPropertyChangeListener("model", event -> query = "");
    }

    protected String getElementText(Object element) {
        return Objects.toString(element, null);
    }

    private int selectionForKey(char ch, ComboBoxModel<?> model) {
        if (!component.isEnabled() || component.isEditable() || Character.isISOControl(ch)) return -1;
        long now = System.nanoTime();
        if (now - lastKeyTime >= QUERY_TIMEOUT || query.length() >= 128) query = "";
        lastKeyTime = now;
        String next = query + String.valueOf(ch).toLowerCase(Locale.ROOT);
        int start = component.getSelectedIndex();
        int size = model.getSize();
        for (int offset = 0; offset < size; offset++) {
            int index = (Math.max(0, start) + offset) % size;
            Object item = model.getElementAt(index);
            String label = item == null ? null : getElementText(item);
            if (label != null && label.toLowerCase(Locale.ROOT).contains(next)) {
                query = next;
                return index;
            }
        }
        query = next;
        return -1;
    }
}
