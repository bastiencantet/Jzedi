package com.intellij.openapi.options.newEditor;

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurableGroup;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.options.ex.Settings;
import com.intellij.openapi.project.Project;
import java.awt.BorderLayout;
import java.awt.Component;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.jetbrains.concurrency.Promise;
import org.jetbrains.concurrency.Promises;

/** Owns one settings form and lazily creates the pages selected within it. */
public final class ConfigurableNavigator extends Settings implements Configurable {
    private final Project project;
    private final JComboBox<Configurable> chooser;
    private final Map<Configurable, JComponent> initialized = new IdentityHashMap<>();
    private final List<Configurable> opened = new ArrayList<>();
    private final JPanel form = new JPanel(new BorderLayout());
    private final JPanel body = new JPanel(new BorderLayout());
    private Configurable selected;
    private String searchText;
    private boolean closed;

    public ConfigurableNavigator(Project project, List<? extends ConfigurableGroup> groups, Configurable initial) {
        super(groups);
        this.project = project;
        var pages = pages();
        chooser = new JComboBox<>(pages.toArray(Configurable[]::new));
        chooser.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean selected, boolean focus) {
                var title = value instanceof Configurable page ? page.getDisplayName() : "";
                return super.getListCellRendererComponent(list, title, index, selected, focus);
            }
        });
        if (pages.size() > 1) form.add(chooser, BorderLayout.NORTH);
        form.add(body, BorderLayout.CENTER);
        DataManager.registerDataProvider(form, key -> {
            if (Settings.KEY.is(key)) return closed ? null : this;
            return CommonDataKeys.PROJECT.is(key) ? project : null;
        });
        if (initial != null && !contains(initial)) throw new IllegalArgumentException("The selected settings page is outside this dialog");
        selected = initial == null && !pages.isEmpty() ? pages.get(0) : initial;
        chooser.setSelectedItem(selected);
        chooser.addActionListener(event -> {
            if (!closed && chooser.getSelectedItem() instanceof Configurable page && page != selected) display(page);
        });
    }

    private static boolean same(Configurable first, Configurable second) { return first == second; }

    private boolean contains(Configurable page) {
        return pages().stream().anyMatch(candidate -> same(candidate, page));
    }

    @Override public String getDisplayName() {
        return chooser.getItemCount() == 1 && selected != null ? selected.getDisplayName() : ShowSettingsUtil.getSettingsMenuName();
    }

    @Override public JComponent createComponent() {
        if (selected != null) display(selected);
        return form;
    }

    private JComponent initialize(Configurable page) {
        var existing = initialized.get(page);
        if (existing != null) return existing;
        try {
            var component = Objects.requireNonNull(page.createComponent(), "The settings page did not create its form");
            page.reset();
            initialized.put(page, component);
            opened.add(page);
            return component;
        } catch (RuntimeException | Error failure) {
            try { page.disposeUIResources(); }
            catch (RuntimeException | Error cleanup) { if (cleanup != failure) failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private void display(Configurable page) {
        var component = initialize(page);
        if (body.getComponentCount() != 1 || body.getComponent(0) != component) {
            body.removeAll();
            body.add(component, BorderLayout.CENTER);
        }
        selected = page;
        if (chooser.getSelectedItem() != page) chooser.setSelectedItem(page);
        revalidate();
    }

    @Override protected Promise<Object> selectImpl(Configurable page) {
        if (!SwingUtilities.isEventDispatchThread() || closed || project != null && project.isDisposed() || !contains(page))
            return Promises.rejectedPromise(new IllegalStateException("The settings page is unavailable"));
        try {
            display(page);
            return Promises.resolvedPromise(null);
        } catch (RuntimeException failure) {
            return Promises.rejectedPromise(failure);
        }
    }

    @Override protected Configurable getConfigurableWithInitializedUiComponentImpl(Configurable page, boolean initialize) {
        if (closed || !SwingUtilities.isEventDispatchThread()) return null;
        if (initialize) initialize(page);
        return initialized.containsKey(page) ? page : null;
    }
    @Override protected void checkModifiedImpl(Configurable page) {
        if (!closed && initialized.containsKey(page)) {
            page.isModified();
            revalidate();
        }
    }
    @Override protected void setSearchText(String text) {
        searchText = text;
        chooser.getAccessibleContext().setAccessibleDescription(text);
    }
    @Override public void revalidate() { form.revalidate(); form.repaint(); }
    @Override public void reload() {
        if (closed) return;
        reset();
        if (searchText != null && selected instanceof com.intellij.openapi.options.SearchableConfigurable)
            select(selected, searchText);
    }
    @Override public boolean isModified() { return opened.stream().anyMatch(Configurable::isModified); }
    @Override public void reset() { List.copyOf(opened).forEach(Configurable::reset); }

    @Override public void apply() throws ConfigurationException {
        var modified = opened.stream().filter(Configurable::isModified).toList();
        for (var page : modified) {
            try { ShowSettingsUtil.validateForm(initialized.get(page)); }
            catch (ConfigurationException error) { display(page); throw error; }
        }
        for (var page : modified) {
            try { page.apply(); }
            catch (ConfigurationException error) { display(page); throw error; }
        }
    }

    @Override public void cancel() { List.copyOf(opened).forEach(Configurable::cancel); }
    @Override public void disposeUIResources() {
        if (closed) return;
        closed = true;
        DataManager.removeDataProvider(form);
        RuntimeException failure = null;
        for (var page : opened) {
            try { page.disposeUIResources(); }
            catch (RuntimeException error) {
                if (failure == null) failure = error;
                else if (failure != error) failure.addSuppressed(error);
            }
        }
        initialized.clear();
        opened.clear();
        body.removeAll();
        if (failure != null) throw failure;
    }
}
