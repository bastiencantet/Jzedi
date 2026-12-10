package com.intellij.openapi.ui;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import java.awt.BorderLayout;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

public abstract class NamedConfigurable<T> implements Configurable {
    private final boolean editable;
    private final Runnable updateTree;
    private JPanel root;
    private JPanel header;
    private JTextField name;
    private JComponent options;
    private boolean changingName;
    private boolean showName = true;

    protected NamedConfigurable() { this(false, null); }
    protected NamedConfigurable(boolean editable, Runnable updateTree) {
        this.editable = editable;
        this.updateTree = updateTree;
    }

    public boolean isNameEditable() { return editable; }
    public abstract void setDisplayName(String value);
    public abstract T getEditableObject();
    public abstract String getBannerSlogan();
    public abstract JComponent createOptionsPanel();
    protected JComponent createTopRightComponent() { return null; }
    public Icon getIcon(boolean expanded) { return null; }
    @Override public String toString() { return getDisplayName(); }

    public void setNameFieldShown(boolean shown) {
        showName = shown;
        if (header != null) header.setVisible(shown);
    }

    protected void checkName(String value) throws ConfigurationException {
        if (value.isEmpty()) throw new ConfigurationException("Name cannot be empty");
    }

    protected boolean isUpdatingNameFieldFromDisplayName() { return changingName; }

    public void updateName() {
        if (name == null || changingName) return;
        changingName = true;
        try { name.setText(getDisplayName()); }
        finally { changingName = false; }
    }

    private void nameChanged() {
        if (changingName || !isNameEditable()) return;
        changingName = true;
        try {
            setDisplayName(name.getText());
            if (updateTree != null) updateTree.run();
        } finally {
            changingName = false;
        }
    }

    @Override public final JComponent createComponent() {
        if (root == null) {
            root = new JPanel(new BorderLayout());
            header = new JPanel(new BorderLayout());
            name = new JTextField(getDisplayName());
            name.setEditable(isNameEditable());
            name.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent event) { nameChanged(); }
                public void removeUpdate(DocumentEvent event) { nameChanged(); }
                public void changedUpdate(DocumentEvent event) { nameChanged(); }
            });
            header.add(new JLabel("Name"), BorderLayout.WEST);
            header.add(name, BorderLayout.CENTER);
            JComponent accessory = createTopRightComponent();
            if (accessory != null) header.add(accessory, BorderLayout.EAST);
            header.setVisible(showName);
            root.add(header, BorderLayout.NORTH);
        }
        if (options == null) {
            options = createOptionsPanel();
            if (options != null) root.add(options, BorderLayout.CENTER);
        }
        return root;
    }

    public JComponent $$$getRootComponent$$$() { return root; }

    protected void resetOptionsPanel() {
        if (options != null) root.remove(options);
        options = null;
    }
}
