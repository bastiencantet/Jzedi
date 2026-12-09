package com.intellij.navigation;
import javax.swing.Icon;

public interface ItemPresentation {
    String getPresentableText();
    default String getLocationString() { return null; }
    default Icon getIcon(boolean unused) { return null; }
}
