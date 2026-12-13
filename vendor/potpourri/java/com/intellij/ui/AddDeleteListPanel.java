package com.intellij.ui;

import com.intellij.openapi.Disposable;
import com.intellij.ui.components.JBList;
import com.intellij.util.ui.StatusText;
import java.awt.BorderLayout;
import java.util.List;
import java.util.Objects;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.ListCellRenderer;
import javax.swing.border.CompoundBorder;

public abstract class AddDeleteListPanel<T> extends PanelWithButtons implements Disposable {
    protected DefaultListModel<T> myListModel;
    protected JBList<T> myList;
    private final String label;
    private boolean disposed;

    public AddDeleteListPanel(String label, List<T> initialItems) {
        this.label = label;
        myListModel = new DefaultListModel<>();
        initialItems.stream().filter(Objects::nonNull).forEach(myListModel::addElement);
        myList = new JBList<>(myListModel);
        myList.setCellRenderer(getListCellRenderer());
        initPanel();
    }

    @Override protected void initPanel() {
        var decorator = ToolbarDecorator.createDecorator(myList).disableUpDownActions().setAddAction(button -> {
            if (!disposed) addElement(findItemToAdd());
        });
        customizeDecorator(decorator);
        setLayout(new BorderLayout());
        add(decorator.createPanel(), BorderLayout.CENTER);
        if (label != null) {
            var border = IdeBorderFactory.createTitledBorder(label, false);
            setBorder(new CompoundBorder(border, getBorder()));
        }
    }

    protected void customizeDecorator(ToolbarDecorator decorator) {}

    public StatusText getEmptyText() { return myList.getEmptyText(); }

    protected void addElement(T item) {
        if (disposed || item == null) return;
        myListModel.addElement(item);
        myList.setSelectedValue(item, true);
    }

    protected abstract T findItemToAdd();

    public Object[] getListItems() { return myListModel.toArray(); }

    @Override protected String getLabelText() { return label; }

    @Override protected JButton[] createButtons() {
        return new JButton[]{new JButton("Add"), new JButton("Remove")};
    }

    @Override protected JComponent createMainComponent() {
        if (!myListModel.isEmpty()) myList.setSelectedIndex(0);
        return ScrollPaneFactory.createScrollPane(myList);
    }

    protected ListCellRenderer<? super T> getListCellRenderer() { return new DefaultListCellRenderer(); }

    @Override public void dispose() {
        if (disposed) return;
        disposed = true;
        myList.setEnabled(false);
        myListModel.clear();
    }
}
