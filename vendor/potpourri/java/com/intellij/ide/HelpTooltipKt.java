package com.intellij.ide;

import com.intellij.openapi.util.text.HtmlChunk;
import javax.swing.JComponent;

public final class HelpTooltipKt {
    private HelpTooltipKt() {}

    public static void setToolTipText(JComponent component, HtmlChunk text) {
        component.setToolTipText(text == null ? null : "<html>" + text + "</html>");
    }
}
