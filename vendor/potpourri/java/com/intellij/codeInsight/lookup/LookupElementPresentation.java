package com.intellij.codeInsight.lookup;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.Icon;

public class LookupElementPresentation {
    private Icon icon;
    private Icon typeIcon;
    private String itemText;
    private String typeText;
    private Color itemTextForeground;
    private final List<TextFragment> tail = new ArrayList<>();
    private boolean bold;
    private boolean italic;
    private boolean underlined;
    private boolean strikeout;
    private boolean typeGrayed;
    private boolean typeIconRightAligned;
    private boolean frozen;

    public void setIcon(Icon icon) { checkMutable(); this.icon = icon; }
    public Icon getIcon() { return icon; }
    public void setItemText(String text) { checkMutable(); itemText = text; }
    public String getItemText() { return itemText; }
    public void setItemTextForeground(Color color) { checkMutable(); itemTextForeground = color; }
    public Color getItemTextForeground() { return itemTextForeground; }
    public void setItemTextBold(boolean value) { checkMutable(); bold = value; }
    public boolean isItemTextBold() { return bold; }
    public void setItemTextItalic(boolean value) { checkMutable(); italic = value; }
    public boolean isItemTextItalic() { return italic; }
    public void setItemTextUnderlined(boolean value) { checkMutable(); underlined = value; }
    public boolean isItemTextUnderlined() { return underlined; }
    public void setStrikeout(boolean value) { checkMutable(); strikeout = value; }
    public boolean isStrikeout() { return strikeout; }
    public void setTypeGrayed(boolean value) { checkMutable(); typeGrayed = value; }
    public boolean isTypeGrayed() { return typeGrayed; }
    public void setTypeIconRightAligned(boolean value) { checkMutable(); typeIconRightAligned = value; }
    public boolean isTypeIconRightAligned() { return typeIconRightAligned; }

    public void setTypeText(String text) { setTypeText(text, null); }

    public void setTypeText(String text, Icon icon) {
        checkMutable();
        typeText = text;
        typeIcon = icon;
    }

    public String getTypeText() { return typeText; }
    public Icon getTypeIcon() { return typeIcon; }

    public void setTailText(String text) { setTailText(text, false); }

    public void setTailText(String text, boolean grayed) {
        clearTail();
        if (text != null) appendTailText(text, grayed);
    }

    public void setTailText(String text, Color color) {
        clearTail();
        if (text != null) appendTail(new TextFragment(text, false, false, color));
    }

    public void appendTailText(String text, boolean grayed) {
        appendTail(new TextFragment(text, grayed, false, null));
    }

    public void appendTailTextItalic(String text, boolean grayed) {
        appendTail(new TextFragment(text, grayed, true, null));
    }

    private void appendTail(TextFragment fragment) {
        checkMutable();
        tail.add(fragment);
    }

    public void clearTail() { checkMutable(); tail.clear(); }

    public String getTailText() {
        if (tail.isEmpty()) return null;
        var text = new StringBuilder();
        for (var part : tail) text.append(part.text);
        return text.toString();
    }

    public List<TextFragment> getTailFragments() { return List.copyOf(tail); }

    public void copyFrom(LookupElementPresentation source) {
        checkMutable();
        if (source == this) return;
        icon = source.icon;
        typeIcon = source.typeIcon;
        itemText = source.itemText;
        typeText = source.typeText;
        itemTextForeground = source.itemTextForeground;
        bold = source.bold;
        italic = source.italic;
        underlined = source.underlined;
        strikeout = source.strikeout;
        typeGrayed = source.typeGrayed;
        typeIconRightAligned = source.typeIconRightAligned;
        tail.clear();
        tail.addAll(source.tail);
    }

    public boolean isReal() { return true; }
    public void freeze() { frozen = true; }

    private void checkMutable() {
        if (frozen) throw new IllegalStateException("Lookup presentation is frozen");
    }

    public static LookupElementPresentation renderElement(LookupElement element) {
        var result = new LookupElementPresentation();
        element.renderElement(result);
        return result;
    }

    public static final class TextFragment {
        public final String text;
        private final boolean grayed;
        private final boolean italic;
        private final Color foreground;

        private TextFragment(String text, boolean grayed, boolean italic, Color foreground) {
            this.text = Objects.requireNonNull(text);
            this.grayed = grayed;
            this.italic = italic;
            this.foreground = foreground;
        }

        public boolean isGrayed() { return grayed; }
        public boolean isItalic() { return italic; }
        public Color getForegroundColor() { return foreground; }
        @Override public String toString() { return text; }

        @Override public boolean equals(Object other) {
            return other instanceof TextFragment that && text.equals(that.text) && grayed == that.grayed
                    && italic == that.italic && Objects.equals(foreground, that.foreground);
        }

        @Override public int hashCode() { return Objects.hash(text, grayed, italic, foreground); }
    }
}
