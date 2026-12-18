package com.intellij.ui.popup.list;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.ListPopup;
import com.intellij.openapi.ui.popup.ListPopupStep;
import com.intellij.openapi.ui.popup.PopupStep;
import com.intellij.ui.popup.WizardPopup;
import java.awt.BorderLayout;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Objects;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionListener;

public class ListPopupImpl<T> extends WizardPopup implements ListPopup, ListPopupStep.ListPopupModelListener {
    private final JList<T> list = new JList<>();
    private final JPanel panel = new JPanel(new BorderLayout());
    private final JTextField search = new JTextField();
    private final ArrayDeque<Frame<T>> parents = new ArrayDeque<>();
    private final Timer hover = new Timer(300, event -> handleSelect(false));
    private ListPopupStep<T> step;
    private java.util.function.Function<? super ListCellRenderer<? super T>, ? extends ListCellRenderer<? super T>> decorate;
    private int maxRows = 10;
    private boolean hoverSubmenu;
    private boolean executeExpanded = true;
    private boolean autoSelection = true;
    private boolean updating;

    private record Frame<T>(ListPopupStep<T> step, T selection, String search) {}

    protected ListPopupImpl() { this(null, null); }
    public ListPopupImpl(ListPopupStep<T> step) { this(null, step); }
    public ListPopupImpl(Project project, ListPopupStep<T> step) {
        super(project);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        panel.add(search, BorderLayout.NORTH);
        panel.add(new JScrollPane(list), BorderLayout.CENTER);
        search.getAccessibleContext().setAccessibleName("Filter choices");
        search.setVisible(false);
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { updateModel(list.getSelectedValue(), false); }
            @Override public void removeUpdate(DocumentEvent event) { updateModel(list.getSelectedValue(), false); }
            @Override public void changedUpdate(DocumentEvent event) { updateModel(list.getSelectedValue(), false); }
        });
        search.addActionListener(event -> handleSelect(true));
        installContent(panel, list);
        registerShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0), event -> handleSelect(false));
        registerShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0), event -> goBack());
        hover.setRepeats(false);
        var mouse = new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                int index = indexAt(event);
                if (index >= 0 && event.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(event)) {
                    list.setSelectedIndex(index);
                    handleSelect(executeExpanded || !getListStep().hasSubstep(list.getSelectedValue()), event);
                }
            }
            @Override public void mouseMoved(MouseEvent event) {
                int index = indexAt(event);
                if (!hoverSubmenu || index < 0) { hover.stop(); return; }
                var value = list.getModel().getElementAt(index);
                if (step.isSelectable(value) && step.hasSubstep(value)) {
                    list.setSelectedIndex(index);
                    hover.restart();
                } else hover.stop();
            }
            @Override public void mouseExited(MouseEvent event) { hover.stop(); }
            private int indexAt(MouseEvent event) {
                int index = list.locationToIndex(event.getPoint());
                return index >= 0 && list.getCellBounds(index, index).contains(event.getPoint()) ? index : -1;
            }
        };
        list.addMouseListener(mouse);
        list.addMouseMotionListener(mouse);
        onCleanup(() -> {
            hover.stop();
            list.removeMouseListener(mouse);
            list.removeMouseMotionListener(mouse);
            if (this.step != null) this.step.removeListener(this);
        });
        if (step != null) setListStep(step);
    }

    public ListPopupImpl(Project project, WizardPopup parent, ListPopupStep<T> step, Object parentValue) { this(project, step); }

    protected final void setListStep(ListPopupStep<T> next) {
        if (step != null) step.removeListener(this);
        step = Objects.requireNonNull(next);
        step.addListener(this);
        setCaption(step.getTitle());
        search.setVisible(step.isSpeedSearchEnabled());
        updating = true;
        try { search.setText(""); }
        finally { updating = false; }
        updateModel(null, true);
    }

    public JList<T> getList() { return list; }
    @Override public ListPopupStep<T> getListStep() { return step; }
    public void setMaxRowCount(int value) { maxRows = Math.max(1, value); if (step != null) updateModel(list.getSelectedValue(), false); }
    public void showUnderneathOfLabel(JLabel label) { showUnderneathOf(label); }
    public int getOriginalSelectedIndex() { return step == null ? -1 : step.getValues().indexOf(list.getSelectedValue()); }
    protected int getSelectedIndex() { return list.getSelectedIndex(); }
    protected java.awt.Rectangle getCellBounds(int index) { return list.getCellBounds(index, index); }
    public Object[] getSelectedValues() { return list.getSelectedValuesList().toArray(); }
    @Override public void addListSelectionListener(ListSelectionListener listener) { list.addListSelectionListener(listener); }
    @Override public void setHandleAutoSelectionBeforeShow(boolean value) { autoSelection = value; }
    @Override public void setShowSubmenuOnHover(boolean value) { hoverSubmenu = value; if (!value) hover.stop(); }
    @Override public boolean isShowSubmenuOnHover() { return hoverSubmenu; }
    @Override public void setExecuteExpandedItemOnClick(boolean value) { executeExpanded = value; }

    public void setRendererWrapper(java.util.function.Function<? super ListCellRenderer<? super T>, ? extends ListCellRenderer<? super T>> value) {
        decorate = value;
        installRenderer();
    }

    @Override protected boolean beforeShow() {
        if (step == null) throw new IllegalStateException("No popup step is configured");
        updateModel(list.getSelectedValue(), true);
        return true;
    }

    protected ListCellRenderer<?> getListElementRenderer() { return null; }

    @SuppressWarnings("unchecked")
    private void installRenderer() {
        var supplied = (ListCellRenderer<? super T>) getListElementRenderer();
        ListCellRenderer<? super T> renderer = supplied == null ? this::renderItem : supplied;
        list.setCellRenderer(decorate == null ? renderer : decorate.apply(renderer));
    }

    private java.awt.Component renderItem(JList<? extends T> source, T value, int index, boolean selected, boolean focused) {
        if (value == null || step == null) return new JLabel();
        var renderer = new DefaultListCellRenderer();
        var label = (JLabel) renderer.getListCellRendererComponent(source, step.getTextFor(value), index, selected, focused);
        label.setIcon(selected ? step.getSelectedIconFor(value) : step.getIconFor(value));
        label.setEnabled(step.isSelectable(value));
        if (step.hasSubstep(value)) label.setText(label.getText() + "  ›");
        var separator = step.getSeparatorAbove(value);
        if (separator == null) return label;
        var row = new JPanel(new BorderLayout());
        row.add(new JLabel(separator.getText(), separator.getIcon(), JLabel.LEADING), BorderLayout.NORTH);
        row.add(label, BorderLayout.CENTER);
        return row;
    }

    private void updateModel(T selected, boolean useDefault) {
        if (updating || step == null) return;
        var model = new DefaultListModel<T>();
        var filter = step.getSpeedSearchFilter();
        var query = search.getText().toLowerCase(Locale.ROOT);
        for (var value : step.getValues()) {
            if (!query.isEmpty() && filter != null && filter.canBeHidden(value)) {
                var text = filter.getIndexedString(value);
                if (text == null || !text.toLowerCase(Locale.ROOT).contains(query)) continue;
            }
            model.addElement(value);
        }
        list.setModel(model);
        list.setVisibleRowCount(Math.max(1, Math.min(model.size(), maxRows)));
        installRenderer();
        if (selected != null && step.isSelectable(selected)) list.setSelectedValue(selected, true);
        if (list.isSelectionEmpty() && useDefault) {
            int index = step.getDefaultOptionIndex();
            if (index >= 0 && index < model.size() && step.isSelectable(model.get(index))) list.setSelectedIndex(index);
        }
        if (list.isSelectionEmpty() && autoSelection && step.isAutoSelectionEnabled()) {
            for (int i = 0; i < model.size(); i++) {
                if (step.isSelectable(model.get(i))) { list.setSelectedIndex(i); break; }
            }
        }
    }

    @Override public void onModelChanged() { runOnEdt(() -> { if (!isDisposed()) updateModel(list.getSelectedValue(), false); }); }
    @Override protected boolean canAccept() { return step != null && list.getSelectedValue() != null && step.isSelectable(list.getSelectedValue()); }
    @Override protected boolean accept(InputEvent input) { return select(true, input); }

    @Override public void handleSelect(boolean finalChoice, InputEvent input) {
        if (finalChoice) closeOk(input);
        else runOnEdt(() -> { if (isVisible()) select(false, input); });
    }

    protected boolean select(boolean finalChoice, InputEvent input) {
        if (!canAccept()) return false;
        var value = list.getSelectedValue();
        if (!finalChoice && !step.hasSubstep(value)) return false;
        var next = step.onChosen(value, finalChoice);
        if (next != PopupStep.FINAL_CHOICE) {
            showStep(next, value);
            return false;
        }
        if (!finalChoice) return false;
        setFinalRunnable(step.getFinalRunnable());
        return true;
    }

    @SuppressWarnings("unchecked")
    private void showStep(PopupStep<?> next, T selection) {
        if (!(next instanceof ListPopupStep<?> listStep)) throw new UnsupportedOperationException("Expected a list submenu step");
        parents.push(new Frame<>(step, selection, search.getText()));
        setListStep((ListPopupStep<T>) listStep);
        if (isVisible() && !isProjectingDialog()) pack(false, true);
    }

    public void goBack() {
        runOnEdt(() -> {
            if (parents.isEmpty()) { cancel(); return; }
            var parent = parents.pop();
            step.canceled();
            setListStep(parent.step());
            search.setText(parent.search());
            updateModel(parent.selection(), true);
            if (isVisible() && !isProjectingDialog()) pack(false, true);
        });
    }

    @Override protected void canceled() {
        if (step != null) step.canceled();
        while (!parents.isEmpty()) parents.pop().step().canceled();
    }

    public void selectAndExpandValue(T value) { runOnEdt(() -> { list.setSelectedValue(value, true); handleSelect(false); }); }
    public void selectAndExecuteValue(T value) { runOnEdt(() -> { list.setSelectedValue(value, true); handleSelect(true); }); }
}
