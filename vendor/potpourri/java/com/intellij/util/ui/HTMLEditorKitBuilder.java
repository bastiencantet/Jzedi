package com.intellij.util.ui;

import javax.swing.text.html.HTMLEditorKit;

public final class HTMLEditorKitBuilder {
    public static final Companion Companion = new Companion();

    public HTMLEditorKit build() { return new HTMLEditorKit(); }

    public static HTMLEditorKit simple() { return new HTMLEditorKitBuilder().build(); }

    public static final class Companion {
        public HTMLEditorKit simple() { return HTMLEditorKitBuilder.simple(); }
    }
}
