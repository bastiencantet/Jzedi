package com.intellij.ui.components;

import com.intellij.ui.SearchTextField;
import java.awt.BorderLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;

public class SearchFieldWithExtension extends JPanel {
    public SearchFieldWithExtension(JComponent extension, SearchTextField search) {
        super(new BorderLayout());
        add(search, BorderLayout.CENTER);
        add(extension, BorderLayout.LINE_END);
    }
}
