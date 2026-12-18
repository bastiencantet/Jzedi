package com.intellij.ui;

import com.intellij.ui.icons.DarkIconProvider;
import com.intellij.ui.icons.IconReplacer;
import com.intellij.ui.icons.IconWithToolTip;
import java.awt.Component;
import java.awt.Graphics;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import javax.swing.Icon;

public class RowIcon implements com.intellij.ui.icons.RowIcon, IconWithToolTip {
    private final Icon[] icons;
    private final Alignment alignment;

    public RowIcon(int count) { this(count, Alignment.CENTER); }
    public RowIcon(int count, Alignment alignment) {
        icons = new Icon[count];
        this.alignment = Objects.requireNonNull(alignment);
    }
    public RowIcon(int count, Alignment alignment, int defaults, kotlin.jvm.internal.DefaultConstructorMarker marker) {
        this(count, (defaults & 2) != 0 ? Alignment.CENTER : alignment);
    }
    public RowIcon(Icon... icons) { this(icons.length); System.arraycopy(icons, 0, this.icons, 0, icons.length); }
    protected RowIcon(RowIcon original) { icons = original.icons.clone(); alignment = original.alignment; }

    @Override public int getIconCount() { return icons.length; }
    @Override public void setIcon(Icon icon, int index) {
        if (icon == this) throw new IllegalArgumentException("Recursive row icon");
        icons[index] = icon;
    }
    @Override public Icon getIcon(int index) { return icons[index]; }
    @Override public List<Icon> getAllIcons() { return Arrays.stream(icons).filter(Objects::nonNull).toList(); }
    @Override public int getIconWidth() {
        int width = 0;
        for (var icon : icons) if (icon != null) width += icon.getIconWidth();
        return width;
    }
    @Override public int getIconHeight() {
        int height = 0;
        for (var icon : icons) if (icon != null) height = Math.max(height, icon.getIconHeight());
        return height;
    }
    @Override public void paintIcon(Component owner, Graphics graphics, int x, int y) {
        int height = getIconHeight();
        for (var icon : icons) {
            if (icon == null) continue;
            int extra = height - icon.getIconHeight();
            int offset = switch (alignment) {
                case TOP -> 0;
                case CENTER -> extra / 2;
                case BOTTOM -> extra;
            };
            icon.paintIcon(owner, graphics, x, y + offset);
            x += icon.getIconWidth();
        }
    }

    public RowIcon copy() { return new RowIcon(this); }
    public com.intellij.ui.icons.RowIcon deepCopy() {
        var copy = copy();
        for (int i = 0; i < icons.length; i++) {
            if (icons[i] instanceof RowIcon row) copy.setIcon(row.deepCopy(), i);
        }
        return copy;
    }

    @Override public RowIcon replaceBy(IconReplacer replacer) {
        var copy = copy();
        for (int i = 0; i < icons.length; i++) {
            if (icons[i] != null) copy.setIcon(replacer.replaceIcon(icons[i]), i);
        }
        return copy;
    }
    @Override public Icon getDarkIcon(boolean dark) {
        var result = copy();
        for (int i = 0; i < icons.length; i++) {
            if (icons[i] instanceof DarkIconProvider provider) result.setIcon(provider.getDarkIcon(dark), i);
        }
        return result;
    }
    @Override public String getToolTip(boolean composite) {
        var labels = new java.util.LinkedHashSet<String>();
        for (var icon : icons) {
            if (icon instanceof IconWithToolTip item) {
                var label = item.getToolTip(true);
                if (label != null && !label.isBlank()) labels.add(label);
            }
        }
        return labels.isEmpty() ? null : String.join(", ", labels);
    }
    @Override public int hashCode() { return 31 * alignment.hashCode() + Arrays.hashCode(icons); }
    @Override public boolean equals(Object other) {
        return other instanceof RowIcon row && alignment == row.alignment && Arrays.equals(icons, row.icons);
    }
}
