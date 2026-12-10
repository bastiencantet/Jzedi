package com.intellij.openapi.editor.ex;

import javax.swing.JComponent;

public class EditorGutterComponentEx extends JComponent {
    public void setPaintBackground(boolean value) { setOpaque(value); }
    public void setShowDefaultGutterPopup(boolean value) { setInheritsPopupMenu(value); }
}
