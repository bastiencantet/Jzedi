package com.intellij.ui.content;

import com.intellij.ui.content.impl.ContentImpl;
import javax.swing.JComponent;

public interface ContentFactory {
    static ContentFactory getInstance() { return ContentImpl::new; }

    Content createContent(JComponent component, String title, boolean lockable);
}
