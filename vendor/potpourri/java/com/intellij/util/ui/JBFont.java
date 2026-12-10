package com.intellij.util.ui;

import java.awt.Font;
import javax.swing.UIManager;

public class JBFont extends Font {
    private JBFont(Font font) { super(font); }

    public static JBFont create(Font font) { return new JBFont(font); }
    public static JBFont label() {
        Font nativeFont = UIManager.getFont("Label.font");
        return create(nativeFont == null ? new Font(Font.DIALOG, Font.PLAIN, 12) : nativeFont);
    }

    public JBFont asBold() { return create(super.deriveFont(Font.BOLD)); }
    public JBFont asItalic() { return create(super.deriveFont(Font.ITALIC)); }
    @Override public JBFont deriveFont(float size) { return create(super.deriveFont(size)); }
}
