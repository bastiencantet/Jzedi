package com.intellij.ide;

import com.intellij.openapi.util.text.HtmlChunk;
import javax.swing.JComponent;

public final class HelpTooltipKt {
    private HelpTooltipKt() {}

    public static void setToolTipText(JComponent component, HtmlChunk text) {
        var context = component.getAccessibleContext();
        Object previous = component.getClientProperty(HelpTooltipKt.class);
        String description = text == null ? null : text.getPlainText();
        if (context != null) {
            String accessibleDescription = context.getAccessibleDescription();
            if (accessibleDescription == null || accessibleDescription.equals(previous)) {
                context.setAccessibleDescription(description);
                component.putClientProperty(HelpTooltipKt.class, description);
            }
        }
        component.setToolTipText(text == null ? null : "<html>" + text + "</html>");
    }
}
