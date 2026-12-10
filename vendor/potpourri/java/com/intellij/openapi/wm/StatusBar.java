package com.intellij.openapi.wm;

import com.intellij.openapi.Disposable;

public interface StatusBar extends Disposable {
    String getInfo();
    void setInfo(String info);
}
