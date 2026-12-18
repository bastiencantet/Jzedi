package com.intellij.openapi.ui.popup;

import com.intellij.openapi.ui.GenericListComponentUpdater;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.Pair;
import com.intellij.ui.popup.SwingComponentPopupBuilder;
import com.intellij.ui.popup.SwingPopup;
import com.intellij.util.Consumer;
import com.intellij.util.Function;
import com.intellij.util.Processor;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionListener;
import javax.swing.tree.TreePath;

public class PopupChooserBuilder<T> implements IPopupChooserBuilder<T> {
    private final JComponent chooser;
    private final JList<T> list;
    private final JPanel content = new JPanel(new BorderLayout());
    private final JPanel top = new JPanel(new BorderLayout());
    private final JScrollPane scroll;
    private final ComponentPopupBuilder component;
    private final List<Pair<ActionListener, KeyStroke>> shortcuts = new ArrayList<>();
    private final List<KeyStroke> chooseStrokes = new ArrayList<>();
    private Function<? super T, String> namer;
    private Consumer<? super T> chosen;
    private Consumer<? super Set<? extends T>> multiple;
    private Consumer<? super T> selected;
    private Runnable legacyChosen;
    private List<T> chosenItems = List.of();
    private boolean selectingOnMove;
    private boolean filterAlwaysVisible;
    private boolean packOnFilter;
    private boolean selectFirst = true;
    private boolean closeOnEnter = true;
    private boolean storeLocation;
    private String dimensionKey;
    private JTextField filter;
    private java.awt.event.KeyAdapter filterTyping;
    private JProgressBar busy;
    private List<T> items;
    private SwingPopup popup;

    public PopupChooserBuilder(JList<T> list) { this(list, list); }
    public PopupChooserBuilder(JTable table) { this(table, null); }
    public PopupChooserBuilder(JTree tree) { this(tree, null); }
    private PopupChooserBuilder(JComponent chooser, JList<T> list) {
        this.chooser = Objects.requireNonNull(chooser);
        this.list = list;
        scroll = new JScrollPane(chooser);
        component = new SwingComponentPopupBuilder(content, chooser);
        addCenterComponentToContentPane(content, scroll);
    }

    protected void addCenterComponentToContentPane(JPanel panel, JComponent center) { panel.add(center, BorderLayout.CENTER); }
    public JComponent getChooserComponent() { return chooser; }
    public JScrollPane getScrollPane() { return scroll; }
    public JComponent getPreferableFocusComponent() { return filter == null ? chooser : filter; }
    @Override public PopupChooserBuilder<T> setRenderer(ListCellRenderer<? super T> renderer) { requireList().setCellRenderer(renderer); return this; }
    @Override public PopupChooserBuilder<T> setItemChosenCallback(Consumer<? super T> value) { chosen = value; return this; }
    @Override public PopupChooserBuilder<T> setItemsChosenCallback(Consumer<? super Set<? extends T>> value) { multiple = value; return this; }
    public PopupChooserBuilder<T> setItemChoosenCallback(Runnable value) { return setItemChosenCallback(value); }
    public PopupChooserBuilder<T> setItemChosenCallback(Runnable value) { legacyChosen = value; return this; }
    @Override public PopupChooserBuilder<T> setItemSelectedCallback(Consumer<? super T> value) { selected = value; return this; }
    @Override public PopupChooserBuilder<T> setCancelOnClickOutside(boolean value) { component.setCancelOnClickOutside(value); return this; }
    @Override public PopupChooserBuilder<T> setTitle(String value) { component.setTitle(value); return this; }
    @Override public PopupChooserBuilder<T> setCouldPin(Processor<? super JBPopup> value) { component.setCouldPin(value); return this; }
    @Override public PopupChooserBuilder<T> setRequestFocus(boolean value) { component.setRequestFocus(value); return this; }
    @Override public PopupChooserBuilder<T> setResizable(boolean value) { component.setResizable(value); return this; }
    @Override public PopupChooserBuilder<T> setMovable(boolean value) { component.setMovable(value); return this; }
    @Override public PopupChooserBuilder<T> setDimensionServiceKey(String value) { dimensionKey = value; return this; }
    @Override public PopupChooserBuilder<T> setUseDimensionServiceForXYLocation(boolean value) { storeLocation = value; return this; }
    @Override public PopupChooserBuilder<T> setCancelCallback(Computable<Boolean> value) { component.setCancelCallback(value); return this; }
    @Override public PopupChooserBuilder<T> setAlpha(float value) { component.setAlpha(value); return this; }
    @Override public PopupChooserBuilder<T> setAutoselectOnMouseMove(boolean value) { selectingOnMove = value; return this; }
    public boolean isAutoselectOnMouseMove() { return selectingOnMove; }
    public PopupChooserBuilder<T> setFilteringEnabled(Function<Object, String> value) { return setNamerForFiltering(value); }
    @Override public PopupChooserBuilder<T> setNamerForFiltering(Function<? super T, String> value) { namer = value; return this; }
    public Function<? super T, String> getItemsNamer() { return namer; }
    @Override public PopupChooserBuilder<T> setFilterAlwaysVisible(boolean value) { filterAlwaysVisible = value; return this; }
    public boolean isFilterAlwaysVisible() { return filterAlwaysVisible; }
    @Override public PopupChooserBuilder<T> setAutoPackHeightOnFiltering(boolean value) { packOnFilter = value; return this; }
    public boolean isAutoPackHeightOnFiltering() { return packOnFilter; }
    @Override public PopupChooserBuilder<T> setModalContext(boolean value) { component.setModalContext(value); return this; }
    @Override public PopupChooserBuilder<T> setMinSize(Dimension value) { component.setMinSize(value); return this; }
    @Override public PopupChooserBuilder<T> registerKeyboardAction(KeyStroke key, ActionListener action) {
        shortcuts.add(Pair.create(Objects.requireNonNull(action), Objects.requireNonNull(key)));
        return this;
    }
    public PopupChooserBuilder<T> addAdditionalChooseKeystroke(KeyStroke value) { chooseStrokes.add(value); return this; }
    @Override public PopupChooserBuilder<T> setAutoSelectIfEmpty(boolean value) { selectFirst = value; return this; }
    @Override public PopupChooserBuilder<T> setCancelKeyEnabled(boolean value) { component.setCancelKeyEnabled(value); return this; }
    @Override public PopupChooserBuilder<T> addListener(JBPopupListener value) { component.addListener(value); return this; }
    @Override public PopupChooserBuilder<T> setSettingButton(Component value) { component.setSettingButtons(value); return this; }
    @Override public PopupChooserBuilder<T> setMayBeParent(boolean value) { component.setMayBeParent(value); return this; }
    @Override public PopupChooserBuilder<T> setCloseOnEnter(boolean value) { closeOnEnter = value; return this; }
    public PopupChooserBuilder<T> setFocusOwners(Component[] owners) { component.setFocusOwners(owners); return this; }
    @Override public PopupChooserBuilder<T> setAdText(String value) { component.setAdText(value); return this; }
    @Override public PopupChooserBuilder<T> setAdText(String value, int alignment) { component.setAdText(value, alignment); return this; }
    @Override public PopupChooserBuilder<T> setAdvertiser(JComponent value) { component.setAdvertiser(value); return this; }
    @Override public PopupChooserBuilder<T> setCancelOnWindowDeactivation(boolean value) { component.setCancelOnWindowDeactivation(value); return this; }
    @Override public PopupChooserBuilder<T> setCancelOnOtherWindowOpen(boolean value) { component.setCancelOnOtherWindowOpen(value); return this; }
    @Override public PopupChooserBuilder<T> setSelectionMode(int mode) { requireList().setSelectionMode(mode); return this; }
    @Override public PopupChooserBuilder<T> setSelectedValue(T value, boolean scroll) { requireList().setSelectedValue(value, scroll); return this; }
    @Override public PopupChooserBuilder<T> setAccessibleName(String value) { chooser.getAccessibleContext().setAccessibleName(value); return this; }
    @Override public PopupChooserBuilder<T> setFont(Font value) { chooser.setFont(value); return this; }
    @Override public PopupChooserBuilder<T> setVisibleRowCount(int rows) { requireList().setVisibleRowCount(rows); return this; }
    public int getVisibleRowCount() { return requireList().getVisibleRowCount(); }
    @Override public PopupChooserBuilder<T> withFixedRendererSize(Dimension size) {
        requireList().setFixedCellWidth(size.width);
        requireList().setFixedCellHeight(size.height);
        return this;
    }
    public PopupChooserBuilder<T> setNorthComponent(JComponent value) { top.add(value, BorderLayout.NORTH); content.add(top, BorderLayout.NORTH); return this; }
    public PopupChooserBuilder<T> setSouthComponent(JComponent value) { content.add(value, BorderLayout.SOUTH); return this; }
    public PopupChooserBuilder<T> setEastComponent(JComponent value) { content.add(value, BorderLayout.EAST); return this; }

    @Override public JBPopup createPopup() {
        if (popup != null) throw new IllegalStateException("The chooser already has a popup");
        if (list != null && selectFirst && list.isSelectionEmpty() && list.getModel().getSize() > 0) list.setSelectedIndex(0);
        if (namer != null || filterAlwaysVisible) setupFilter();
        if (dimensionKey != null) component.setDimensionServiceKey(null, dimensionKey, storeLocation);
        component.setKeyboardActions(shortcuts).setOkHandler(this::deliverChoice);
        popup = (SwingPopup) component.createPopup();
        popup.setSelectionHandler(this::hasSelection, () -> chosenItems = selection(), closeOnEnter);
        for (var stroke : chooseStrokes) popup.registerShortcut(stroke, event -> popup.closeOk(null));
        installInteraction();
        return popup;
    }

    private void deliverChoice() {
        var selection = chosenItems;
        chosenItems = List.of();
        if (legacyChosen != null) legacyChosen.run();
        if (chosen != null && !selection.isEmpty()) chosen.consume(selection.get(0));
        if (multiple != null && !selection.isEmpty()) multiple.consume(java.util.Collections.unmodifiableSet(new LinkedHashSet<>(selection)));
    }

    private boolean hasSelection() {
        if (list != null) return !list.isSelectionEmpty();
        if (chooser instanceof JTable table) return table.getSelectedRowCount() > 0;
        return !((JTree) chooser).isSelectionEmpty();
    }

    @SuppressWarnings("unchecked")
    private List<T> selection() {
        if (list != null) return List.copyOf(list.getSelectedValuesList());
        if (chooser instanceof JTable table) {
            var values = new ArrayList<T>();
            for (int row : table.getSelectedRows()) {
                int column = Math.max(0, table.getSelectedColumn());
                if (table.getColumnCount() > 0) values.add((T) table.getValueAt(row, column));
            }
            return values;
        }
        var values = new ArrayList<T>();
        var paths = ((JTree) chooser).getSelectionPaths();
        if (paths != null) for (TreePath path : paths) values.add((T) path.getLastPathComponent());
        return values;
    }

    private void installInteraction() {
        var choose = new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() != 2 || !SwingUtilities.isLeftMouseButton(event)) return;
                if (list != null && itemAt(event) < 0) return;
                popup.closeOk(event);
            }
            @Override public void mouseMoved(MouseEvent event) {
                if (!selectingOnMove || list == null) return;
                int index = itemAt(event);
                if (index >= 0) list.setSelectedIndex(index);
            }
            private int itemAt(MouseEvent event) {
                int index = list.locationToIndex(event.getPoint());
                return index >= 0 && list.getCellBounds(index, index).contains(event.getPoint()) ? index : -1;
            }
        };
        chooser.addMouseListener(choose);
        chooser.addMouseMotionListener(choose);
        popup.onCleanup(() -> { chooser.removeMouseListener(choose); chooser.removeMouseMotionListener(choose); });
        if (list != null && selected != null) {
            ListSelectionListener listener = event -> {
                if (!event.getValueIsAdjusting()) selected.consume(list.getSelectedValue());
            };
            list.addListSelectionListener(listener);
            popup.onCleanup(() -> list.removeListSelectionListener(listener));
        }
        if (filter != null) filter.addActionListener(event -> { if (closeOnEnter) popup.closeOk(null); });
        if (filterTyping != null) {
            chooser.addKeyListener(filterTyping);
            popup.onCleanup(() -> chooser.removeKeyListener(filterTyping));
        }
    }

    private void setupFilter() {
        var list = requireList();
        if (items == null) items = values(list.getModel());
        filter = new JTextField();
        filter.getAccessibleContext().setAccessibleName("Filter choices");
        top.add(filter, BorderLayout.CENTER);
        content.add(top, BorderLayout.NORTH);
        if (!filterAlwaysVisible) {
            filter.setVisible(false);
            filterTyping = new java.awt.event.KeyAdapter() {
                @Override public void keyTyped(KeyEvent event) {
                    if (filter.isVisible() || Character.isISOControl(event.getKeyChar()) || event.isControlDown() || event.isMetaDown()) return;
                    filter.setVisible(true);
                    filter.setText(String.valueOf(event.getKeyChar()));
                    filter.requestFocusInWindow();
                    event.consume();
                }
            };
        }
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { filterModel(); }
            @Override public void removeUpdate(DocumentEvent event) { filterModel(); }
            @Override public void changedUpdate(DocumentEvent event) { filterModel(); }
        });
    }

    private void filterModel() {
        var list = requireList();
        String query = filter == null ? "" : filter.getText().toLowerCase(Locale.ROOT);
        var selection = list.getSelectedValue();
        var model = new DefaultListModel<T>();
        for (var item : items) {
            String name = namer == null ? String.valueOf(item) : namer.fun(item);
            if (query.isEmpty() || name != null && name.toLowerCase(Locale.ROOT).contains(query)) model.addElement(item);
        }
        list.setModel(model);
        list.setSelectedValue(selection, true);
        if (list.isSelectionEmpty() && selectFirst && !model.isEmpty()) list.setSelectedIndex(0);
        if (packOnFilter && popup != null && popup.isVisible()) popup.pack(false, true);
    }

    private static <T> List<T> values(ListModel<T> model) {
        var values = new ArrayList<T>();
        for (int i = 0; i < model.getSize(); i++) values.add(model.getElementAt(i));
        return values;
    }

    private JList<T> requireList() {
        if (list == null) throw new UnsupportedOperationException("This option requires a list chooser");
        return list;
    }

    @Override public GenericListComponentUpdater<T> getBackgroundUpdater() {
        return new GenericListComponentUpdater<>() {
            @Override public void replaceModel(List<? extends T> values) {
                var snapshot = new ArrayList<T>(values);
                update(() -> { items = snapshot; filterModel(); });
            }
            @Override public void paintBusy(boolean value) {
                update(() -> {
                    if (busy == null) {
                        busy = new JProgressBar();
                        busy.setIndeterminate(true);
                        top.add(busy, BorderLayout.SOUTH);
                        content.add(top, BorderLayout.NORTH);
                    }
                    busy.setVisible(value);
                });
            }
            private void update(Runnable operation) {
                SwingUtilities.invokeLater(() -> { if (popup == null || !popup.isDisposed()) operation.run(); });
            }
        };
    }
}
