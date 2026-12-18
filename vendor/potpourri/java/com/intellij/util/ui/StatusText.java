package com.intellij.util.ui;

import com.intellij.ui.SimpleColoredComponent;
import com.intellij.ui.SimpleTextAttributes;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/** Styled empty-state rows rendered on the owner, with optional links on individual runs. */
public class StatusText {
    public static final String TEXT_PROPERTY = "StatusText.text";
    public static final SimpleTextAttributes DEFAULT_ATTRIBUTES = SimpleTextAttributes.GRAYED_ATTRIBUTES;
    private static final int COLUMN_GAP = 12;

    private record Run(String text, SimpleTextAttributes style, Runnable action) {}

    private static final class Row {
        final SimpleColoredComponent component = new SimpleColoredComponent();
        final List<Run> runs = new ArrayList<>();
        int gap = 2;

        void changeFont(Font font) {
            var icon = component.getIcon();
            component.clear();
            component.setIcon(icon);
            component.setFont(font);
            for (var run : runs) component.append(run.text, run.style, run.action);
        }
    }

    private final TreeMap<Integer, TreeMap<Integer, Row>> columns = new TreeMap<>();
    private Component owner;
    private Component mouseTarget;
    private boolean center = true;
    private boolean aboveCenter = true;
    private boolean trailingGap;
    private boolean useDefault;
    private Font font;
    private final String defaultText;
    private final MouseAdapter listener = new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent event) {
            if (owner == null || !isStatusVisible() || !SwingUtilities.isLeftMouseButton(event)
                    || event.getClickCount() != 1 || event.isConsumed()) return;
            Point point = SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), owner);
            layoutRows();
            for (var column : columns.values()) {
                for (var row : column.values()) {
                    var component = row.component;
                    if (component.getBounds().contains(point)
                            && component.getFragmentTagAt(point.x - component.getX()) instanceof Runnable action) {
                        event.consume();
                        action.run();
                        return;
                    }
                }
            }
        }
    };

    public StatusText() { this(null, getDefaultEmptyText()); }
    public StatusText(JComponent owner) { this(owner, ""); }
    public StatusText(JComponent owner, String defaultText) {
        this.defaultText = Objects.requireNonNull(defaultText);
        useDefault = true;
        if (owner != null) attachTo(owner);
    }

    public static String getDefaultEmptyText() { return "Nothing to show"; }
    protected boolean isStatusVisible() { return true; }
    protected boolean isFontSet() { return font != null; }
    public void resetFont() { setFont(null); }

    public void setFont(Font value) {
        font = value;
        columns.values().forEach(column -> column.values().forEach(row -> row.changeFont(value)));
        repaintOwner();
    }

    public void attachTo(Component value) { attachTo(value, value); }
    public void attachTo(Component value, Component target) {
        if (mouseTarget != null) mouseTarget.removeMouseListener(listener);
        owner = value;
        mouseTarget = target;
        if (target != null) target.addMouseListener(listener);
        repaintOwner();
    }

    public boolean isCenterAlignText() { return center; }
    public void setCenterAlignText(boolean value) { center = value; repaintOwner(); }
    public final boolean isShowAboveCenter() { return aboveCenter; }
    public final StatusText setShowAboveCenter(boolean value) { aboveCenter = value; repaintOwner(); return this; }

    private void repaintOwner() {
        if (owner != null) owner.repaint();
    }

    private void changed() {
        if (owner instanceof JComponent component) component.putClientProperty(TEXT_PROPERTY, getText());
        repaintOwner();
    }

    private Row row(int column, int line) {
        if (column < 0 || line < 0) throw new IllegalArgumentException("Invalid status text position");
        return columns.computeIfAbsent(column, key -> new TreeMap<>()).computeIfAbsent(line, key -> {
            var result = new Row();
            if (font != null) result.component.setFont(font);
            return result;
        });
    }

    private int currentLine() {
        var column = columns.get(0);
        return column == null || column.isEmpty() ? 0 : column.lastKey();
    }

    private void showDefault() {
        if (useDefault && !defaultText.isEmpty() && row(0, 0).runs.isEmpty()) {
            var first = row(0, 0);
            first.runs.add(new Run(defaultText, DEFAULT_ATTRIBUTES, null));
            first.component.append(defaultText, DEFAULT_ATTRIBUTES);
        }
    }

    public String getText() {
        if (useDefault) return defaultText;
        var lines = new ArrayList<String>();
        for (var column : columns.values()) {
            for (var row : column.values()) {
                if (!row.runs.isEmpty()) lines.add(row.component.getCharSequence(false).toString());
            }
        }
        return String.join("\n", lines);
    }

    public StatusText setText(String value) { return setText(value, DEFAULT_ATTRIBUTES); }
    public StatusText setText(String value, SimpleTextAttributes style) {
        columns.clear();
        useDefault = false;
        return appendText(Objects.toString(value, ""), style, null);
    }

    public StatusText clear() {
        columns.clear();
        useDefault = false;
        changed();
        return this;
    }

    public StatusText appendText(String text) { return appendText(text, DEFAULT_ATTRIBUTES); }
    public StatusText appendText(String text, SimpleTextAttributes style) { return appendText(text, style, null); }
    public StatusText appendText(String text, SimpleTextAttributes style, ActionListener action) {
        return appendText(0, currentLine(), null, text, style, action);
    }

    public StatusText appendText(int column, int line, String text, SimpleTextAttributes style, ActionListener action) {
        return appendText(column, line, null, text, style, action);
    }

    public StatusText appendText(int column, int line, Icon icon, String text, SimpleTextAttributes style,
                                 ActionListener action) {
        Objects.requireNonNull(text);
        Objects.requireNonNull(style);
        if (useDefault) columns.clear();
        useDefault = false;
        var row = row(column, line);
        if (icon != null) row.component.setIcon(icon);
        Runnable run = action == null ? null : () -> action.actionPerformed(
                new ActionEvent(row.component, ActionEvent.ACTION_PERFORMED, text));
        row.runs.add(new Run(text, style, run));
        row.component.append(text, style, run);
        changed();
        return this;
    }

    public StatusText appendText(boolean primary, int line, Icon icon, String text,
                                 SimpleTextAttributes style, ActionListener action) {
        return appendText(primary ? 0 : 1, line, icon, text, style, action);
    }

    public StatusText appendText(boolean primary, int line, String text, SimpleTextAttributes style, ActionListener action) {
        return appendText(primary, line, null, text, style, action);
    }

    public StatusText appendSecondaryText(String text, SimpleTextAttributes style, ActionListener action) {
        return appendText(0, 1, text, style, action);
    }

    public StatusText appendLine(String line) { return appendLine(line, DEFAULT_ATTRIBUTES, null); }
    public StatusText appendLine(String text, SimpleTextAttributes style, ActionListener action) {
        return appendLine(null, text, style, action);
    }

    public StatusText appendLine(Icon icon, String text, SimpleTextAttributes style, ActionListener action) {
        int next = getText().isEmpty() || useDefault ? 0 : Math.addExact(currentLine(), 1);
        return appendText(0, next, icon, text, style, action);
    }

    public StatusText withUnscaledGapAfter(int gap) {
        row(0, currentLine()).gap = Math.max(0, gap);
        repaintOwner();
        return this;
    }

    public StatusText forceGapAfterLastLine() { trailingGap = true; repaintOwner(); return this; }
    public SimpleColoredComponent getComponent() { showDefault(); return row(0, 0).component; }
    public SimpleColoredComponent getSecondaryComponent() { return row(0, 1).component; }

    public Iterable<JComponent> getWrappedFragmentsIterable() {
        showDefault();
        return columns.values().stream().flatMap(column -> column.values().stream())
                .<JComponent>map(row -> row.component).toList();
    }

    private Dimension size(TreeMap<Integer, Row> column) {
        var size = new Dimension();
        for (var row : column.values()) {
            var preferred = row.component.getPreferredSize();
            size.width = Math.max(size.width, preferred.width);
            size.height += preferred.height;
            if (trailingGap || row != column.lastEntry().getValue()) size.height += row.gap;
        }
        return size;
    }

    public Dimension getPreferredSize() {
        showDefault();
        var result = new Dimension();
        for (var column : columns.values()) {
            var size = size(column);
            if (result.width != 0) result.width += COLUMN_GAP;
            result.width += size.width;
            result.height = Math.max(result.height, size.height);
        }
        return result;
    }

    protected Rectangle getTextComponentBound() {
        var size = getPreferredSize();
        int width = owner == null ? size.width : owner.getWidth();
        int height = owner == null ? size.height : owner.getHeight();
        return new Rectangle((width - size.width) / 2, (height - size.height) / (aboveCenter ? 3 : 2),
                size.width, size.height);
    }

    public Point getPointBelow() {
        var bounds = getTextComponentBound();
        return new Point(bounds.x, bounds.y + bounds.height);
    }

    protected Rectangle adjustComponentBounds(JComponent component, Rectangle bounds) { return bounds; }

    private void layoutRows() {
        var bounds = getTextComponentBound();
        int x = bounds.x;
        for (var column : columns.values()) {
            int width = size(column).width;
            int y = bounds.y;
            for (var row : column.values()) {
                var component = row.component;
                var size = component.getPreferredSize();
                int left = x + (center ? (width - size.width) / 2 : 0);
                component.setBounds(adjustComponentBounds(component, new Rectangle(left, y, size.width, size.height)));
                component.doLayout();
                y += size.height + row.gap;
            }
            x += width + COLUMN_GAP;
        }
    }

    public void paint(Component component, Graphics graphics) {
        if (component != owner || !isStatusVisible()) return;
        layoutRows();
        for (var column : columns.values()) {
            for (var row : column.values()) {
                var cell = row.component;
                var target = graphics.create(cell.getX(), cell.getY(), cell.getWidth(), cell.getHeight());
                try { cell.paint(target); } finally { target.dispose(); }
            }
        }
    }

    @Override public String toString() { return getText(); }
}
