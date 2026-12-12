package com.intellij.openapi.options;

import com.intellij.ui.dsl.builder.Panel;

public interface UiDslUnnamedConfigurable extends UnnamedConfigurable {
    void createContent(Panel panel);
}
