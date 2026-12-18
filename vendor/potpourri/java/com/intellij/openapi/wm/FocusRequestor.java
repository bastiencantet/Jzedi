package com.intellij.openapi.wm;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.ActionCallback;
import java.awt.Component;

public interface FocusRequestor extends Disposable {
    ActionCallback requestFocus(Component component, boolean forced);
}
