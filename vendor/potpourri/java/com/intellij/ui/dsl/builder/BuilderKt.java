package com.intellij.ui.dsl.builder;

import com.intellij.openapi.observable.properties.ObservableProperty;
import com.intellij.openapi.ui.ComponentValidator;
import com.intellij.openapi.ui.DialogPanel;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.dsl.gridLayout.UnscaledGaps;
import com.intellij.ui.dsl.gridLayout.UnscaledGapsKt;
import com.intellij.ui.dsl.gridLayout.UnscaledGapsY;
import com.intellij.ui.layout.ValidationInfoBuilder;
import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import kotlin.jvm.functions.Function2;
import kotlin.ranges.IntRange;

public final class BuilderKt {
    private static final IntelliJSpacingConfiguration SPACING = new IntelliJSpacingConfiguration();

    private BuilderKt() {}

    public static DialogPanel panel(Function1<? super Panel, ?> content) {
        var form = new DialogPanel();
        var rows = new GridPanel(form);
        content.invoke(rows);
        rows.addBottomSpace();
        return form;
    }

    private static GridBagConstraints constraints(int column, int row) {
        var constraints = new GridBagConstraints();
        constraints.gridx = column;
        constraints.gridy = row;
        constraints.anchor = GridBagConstraints.LINE_START;
        return constraints;
    }

    private static Insets insets(UnscaledGaps gaps) {
        return new Insets(gaps.getTop(), gaps.getLeft(), gaps.getBottom(), gaps.getRight());
    }

    private static final class GridPanel implements Panel {
        private final DialogPanel component;
        private final GridCell<DialogPanel> parent;
        private final JPanel bottomSpace = new JPanel();
        private ButtonGroup buttons;
        private final List<GridRow> rows = new ArrayList<>();

        private void alignColumns() {
            int count = 0;
            for (var row : rows) count = Math.max(count, row.sharedColumns());
            int[] widths = new int[count];
            for (var row : rows) {
                for (int i = 0; i < row.sharedColumns(); i++) {
                    var cell = row.cells.get(i);
                    var item = cell.wrapper == null ? cell.component : cell.wrapper;
                    var margin = cell.position.insets;
                    widths[i] = Math.max(widths[i], item.getPreferredSize().width + margin.left + margin.right);
                }
            }
            for (var row : rows) {
                var layout = (GridBagLayout) row.component.getLayout();
                layout.columnWidths = java.util.Arrays.copyOf(widths, row.sharedColumns());
                row.component.revalidate();
            }
        }
        private int index;
        private int flexibleRows;

        GridPanel(DialogPanel component) { this(component, null); }

        GridPanel(DialogPanel component, GridCell<DialogPanel> parent) {
            this.component = component;
            this.parent = parent;
        }

        public Row row(JLabel label, Function1<? super Row, ?> content) {
            component.remove(bottomSpace);
            var position = constraints(0, index++);
            position.fill = GridBagConstraints.BOTH;
            position.weightx = 1;
            var row = new GridRow(this, position);
            rows.add(row);
            component.add(row.component, position);
            if (label != null) row.cell(label);
            content.invoke(row);
            for (var cell : row.cells) cell.applyComponentGaps();
            if (row.sharedColumns() > 0) alignColumns();
            addBottomSpace();
            return row;
        }

        private GridPanel addPanel(Function1<? super Panel, ?> content, ButtonGroup group) {
            var nested = new DialogPanel();
            nested.setOpaque(false);
            component.registerIntegratedPanel(nested);
            var position = constraints(0, index++);
            position.fill = GridBagConstraints.HORIZONTAL;
            position.weightx = 1;
            component.remove(bottomSpace);
            component.add(nested, position);
            var grid = new GridPanel(nested);
            grid.buttons = group;
            content.invoke(grid);
            addBottomSpace();
            return grid;
        }

        public Panel panel(Function1<? super Panel, ?> content) {
            return addPanel(content, buttons);
        }

        public RowsRange indent(Function1<? super Panel, ?> content) {
            var nested = addPanel(content, buttons);
            nested.customize(UnscaledGapsKt.UnscaledGaps(0, 12, 0, 0));
            return new GridRows(nested.component);
        }

        public ButtonsGroup buttonsGroup(String title, boolean indent, Function1<? super Panel, ?> content) {
            if (title != null) row(title, ignored -> null);
            var nested = addPanel(content, new ButtonGroup());
            if (indent) nested.customize(UnscaledGapsKt.UnscaledGaps(0, 12, 0, 0));
            return new GridRows(nested.component);
        }

        public Row group(String title, boolean indent, Function1<? super Panel, ?> content) {
            row(title, ignored -> null);
            return row((JLabel) null, nested -> {
                var group = nested.panel(content).resizableColumn();
                if (indent) group.customize(UnscaledGapsKt.UnscaledGaps(0, 12, 0, 0));
                return null;
            });
        }

        void addBottomSpace() {
            if (flexibleRows != 0 || bottomSpace.getParent() != null) return;
            var position = constraints(0, index);
            position.weighty = 1;
            bottomSpace.setOpaque(false);
            component.add(bottomSpace, position);
        }

        public CellBase visibleIf(ObservableProperty<Boolean> condition) {
            CellBase.bindVisibility(component, condition);
            return this;
        }

        public Panel resizableColumn() {
            if (parent != null) parent.resizableColumn();
            return this;
        }

        public Panel customize(UnscaledGaps gaps) {
            if (parent != null) parent.customize(gaps);
            else component.setBorder(BorderFactory.createEmptyBorder(gaps.getTop(), gaps.getLeft(), gaps.getBottom(), gaps.getRight()));
            return this;
        }
    }

    private record GridRows(DialogPanel container) implements ButtonsGroup {
        @Override public ButtonsGroup visible(boolean visible) {
            container.setVisible(visible);
            return this;
        }

        @Override public ButtonsGroup enabled(boolean enabled) {
            setEnabled(container, enabled);
            return this;
        }

        private static void setEnabled(java.awt.Component control, boolean enabled) {
            control.setEnabled(enabled);
            if (control instanceof java.awt.Container parent)
                for (var child : parent.getComponents()) setEnabled(child, enabled);
        }
    }

    private static final class GridRow implements Row {
        private final JPanel component = new JPanel(new GridBagLayout());
        private final GridPanel panel;
        private final GridBagConstraints position;
        private final JPanel trailingSpace = new JPanel();
        private final List<GridCell<?>> cells = new ArrayList<>();
        private int index;

        private RowLayout mode = RowLayout.INDEPENDENT;

        private int sharedColumns() {
            return switch (mode) {
                case INDEPENDENT -> 0;
                case LABEL_ALIGNED -> Math.min(1, cells.size());
                case PARENT_GRID -> cells.size();
            };
        }

        @Override public Row layout(RowLayout layout) {
            mode = java.util.Objects.requireNonNull(layout);
            panel.alignColumns();
            return this;
        }

        GridRow(GridPanel panel, GridBagConstraints position) {
            this.panel = panel;
            this.position = position;
            component.setOpaque(false);
            trailingSpace.setOpaque(false);
        }

        @Override public Row enabled(boolean enabled) {
            com.intellij.util.ui.UIUtil.setEnabled(component, enabled, true);
            return this;
        }

        @Override public Row customize(UnscaledGapsY gaps) {
            setVerticalGaps(gaps.getTop(), gaps.getBottom());
            return this;
        }

        @Override public Row topGap(TopGap gap) {
            setVerticalGaps(gap.pixels, position.insets.bottom);
            return this;
        }

        @Override public Row bottomGap(BottomGap gap) {
            setVerticalGaps(position.insets.top, gap.pixels);
            return this;
        }

        private void setVerticalGaps(int top, int bottom) {
            Insets previous = position.insets;
            position.insets = new Insets(top, previous.left, bottom, previous.right);
            ((GridBagLayout)panel.component.getLayout()).setConstraints(component, position);
            panel.component.revalidate();
        }

        public <T extends JComponent> Cell<T> cell(T control) {
            return add(control);
        }

        @Override public Cell<JBTextField> intTextField(IntRange range, Integer keyboardStep) {
            var field = new JBTextField(6);
            TextFieldKt.configureIntegerField(field, range, keyboardStep);
            var cell = add(field);
            cell.validationOnInput(TextFieldKt::integerValidation);
            panel.component.addValidationCallback(() -> {
                if (shouldSaveBinding(cell)) TextFieldKt.intValue(field);
            });
            return cell;
        }

        private <T extends JComponent> GridCell<T> add(T control) {
            component.remove(trailingSpace);
            var position = constraints(index++, 0);
            component.add(control, position);
            if (control instanceof JRadioButton radio && panel.buttons != null) panel.buttons.add(radio);
            addTrailingSpace();
            var cell = new GridCell<>(this, control, position);
            cells.add(cell);
            return cell;
        }

        private void addTrailingSpace() {
            var layout = (GridBagLayout) component.getLayout();
            for (var child : component.getComponents()) {
                if (layout.getConstraints(child).weightx > 0) return;
            }
            var space = constraints(index, 0);
            space.weightx = 1;
            component.add(trailingSpace, space);
        }

        public Panel panel(Function1<? super Panel, ?> content) {
            var nested = new DialogPanel();
            nested.setOpaque(false);
            panel.component.registerIntegratedPanel(nested);
            var grid = new GridPanel(nested, add(nested));
            grid.buttons = panel.buttons;
            content.invoke(grid);
            return grid;
        }

        public Placeholder placeholder() {
            var wrapper = new JPanel(new BorderLayout());
            wrapper.setOpaque(false);
            var cell = add(wrapper);
            return new Placeholder() {
                @Override public Placeholder align(Align alignment) {
                    cell.align(alignment);
                    return this;
                }

                @Override public void setComponent(JComponent control) {
                    wrapper.removeAll();
                    if (control != null) wrapper.add(control, BorderLayout.CENTER);
                    wrapper.revalidate();
                    wrapper.repaint();
                }
            };
        }

        public Row visible(boolean visible) {
            component.setVisible(visible);
            return this;
        }

        public Row visibleIf(ObservableProperty<Boolean> condition) {
            CellBase.bindVisibility(component, condition);
            return this;
        }

        public Row resizableRow() {
            if (position.weighty == 0) panel.flexibleRows++;
            position.weighty = 1;
            ((GridBagLayout) panel.component.getLayout()).setConstraints(component, position);
            panel.component.remove(panel.bottomSpace);
            panel.component.revalidate();
            return this;
        }
    }

    static boolean shouldSaveBinding(Cell<?> cell) {
        return !(cell instanceof GridCell<?> grid) || !grid.applyIfEnabled || grid.component.isEnabled();
    }

    private static final class GridCell<T extends JComponent> implements Cell<T> {
        private final GridRow row;
        private final T component;
        private JPanel wrapper;
        private JLabel label;
        private JEditorPane comment;
        private final GridBagConstraints position;
        private boolean fillWidth;
        private boolean fillHeight;
        private boolean customGaps;
        private boolean applyIfEnabled;

        GridCell(GridRow row, T component, GridBagConstraints position) {
            this.row = row;
            this.component = component;
            this.position = position;
        }

        public T getComponent() { return component; }

        public Cell<T> label(String text, LabelPosition location) {
            if (label == null) {
                label = new JLabel();
                label.setLabelFor(component);
            }
            label.setText(text);
            wrapper().add(label, location == LabelPosition.TOP ? BorderLayout.NORTH : BorderLayout.LINE_START);
            return update();
        }

        @Override public Cell<T> comment(String text, int maxLineLength, HyperlinkEventAction action) {
            var container = wrapper();
            if (comment != null) container.remove(comment);
            comment = Row.description(text, action);
            comment.setForeground(com.intellij.util.ui.JBUI.CurrentTheme.ContextHelp.FOREGROUND);
            if (maxLineLength > 0) {
                var size = comment.getPreferredSize();
                int characterWidth = Math.max(1, comment.getFontMetrics(comment.getFont()).charWidth('m'));
                int width = (int)Math.min(size.width, (long)maxLineLength * characterWidth);
                if (width > 0 && width < size.width) comment.setSize(width, Integer.MAX_VALUE);
            }
            container.add(comment, BorderLayout.SOUTH);
            return update();
        }

        private JPanel wrapper() {
            if (wrapper == null) {
                wrapper = new JPanel(new BorderLayout(8, 4)) {
                    @Override public boolean isVisible() { return super.isVisible() && component.isVisible(); }
                };
                wrapper.setOpaque(false);
                int order = row.component.getComponentZOrder(component);
                row.component.remove(component);
                wrapper.add(component, BorderLayout.CENTER);
                row.component.add(wrapper, position, order);
            }
            return wrapper;
        }

        public Cell<T> align(Align alignment) {
            Align horizontal = alignment instanceof AlignKt.Axes axes ? axes.x() : alignment;
            Align vertical = alignment instanceof AlignKt.Axes axes ? axes.y() : alignment;
            if (horizontal == Align.FILL || horizontal instanceof AlignX.FILL) fillWidth = true;
            if (vertical == Align.FILL || vertical instanceof AlignY.FILL) fillHeight = true;
            if (horizontal instanceof AlignX.CENTER) {
                position.anchor = switch (position.anchor) {
                    case GridBagConstraints.FIRST_LINE_START -> GridBagConstraints.NORTH;
                    case GridBagConstraints.LAST_LINE_START -> GridBagConstraints.SOUTH;
                    default -> GridBagConstraints.CENTER;
                };
            }
            boolean centered = position.anchor == GridBagConstraints.CENTER || position.anchor == GridBagConstraints.NORTH
                    || position.anchor == GridBagConstraints.SOUTH;
            if (vertical instanceof AlignY.TOP)
                position.anchor = centered ? GridBagConstraints.NORTH : GridBagConstraints.FIRST_LINE_START;
            if (vertical instanceof AlignY.BOTTOM)
                position.anchor = centered ? GridBagConstraints.SOUTH : GridBagConstraints.LAST_LINE_START;
            position.fill = fillWidth && fillHeight ? GridBagConstraints.BOTH
                : fillWidth ? GridBagConstraints.HORIZONTAL : fillHeight ? GridBagConstraints.VERTICAL : GridBagConstraints.NONE;
            if (fillHeight) position.weighty = 1;
            return update();
        }

        public Cell<T> customize(UnscaledGaps gaps) {
            customGaps = true;
            position.insets = insets(gaps);
            return update();
        }

        private void applyComponentGaps() {
            if (customGaps) return;
            var gap = (VerticalComponentGap) component.getClientProperty(DslComponentProperty.VERTICAL_COMPONENT_GAP);
            if (gap == null) return;
            var margin = position.insets;
            position.insets = new Insets(verticalGap(gap.getTop(), margin.top), margin.left,
                    verticalGap(gap.getBottom(), margin.bottom), margin.right);
            update();
        }

        private static int verticalGap(Boolean enabled, int previous) {
            if (enabled == null) return previous;
            return enabled ? SPACING.getVerticalComponentGap() : 0;
        }

        public Cell<T> gap(RightGap gap) {
            var margin = position.insets;
            position.insets = new Insets(margin.top, margin.left, margin.bottom, gap.pixels);
            return update();
        }

        public Cell<T> resizableColumn() {
            position.weightx = 1;
            row.component.remove(row.trailingSpace);
            return update();
        }

        @Override public Cell<T> validationOnApply(
                Function2<? super ValidationInfoBuilder, ? super T, ValidationInfo> validation) {
            var interactive = ComponentValidator.CWBB_PROVIDER.apply(component);
            row.panel.component.addValidationCallback(() -> {
                if (!interactive.isEnabled() || !component.isVisible()) return;
                var result = validation.invoke(new ValidationInfoBuilder(interactive), component);
                if (result != null && !result.okEnabled && !result.warning)
                    throw new DialogPanel.InvalidInput(result.message);
            });
            return this;
        }

        @Override public Cell<T> validationOnInput(
                Function2<? super ValidationInfoBuilder, ? super T, ValidationInfo> validation) {
            var interactive = ComponentValidator.CWBB_PROVIDER.apply(component);
            row.panel.component.addInputValidator(() -> interactive.isEnabled() && component.isVisible()
                    ? validation.invoke(new ValidationInfoBuilder(interactive), component) : null);
            return this;
        }

        @Override public Cell<T> validationRequestor(Function1<? super Function0<Unit>, Unit> requestor) {
            row.panel.component.addValidationRequestor(requestor);
            return this;
        }

        @Override public Cell<T> applyIfEnabled() {
            applyIfEnabled = true;
            return this;
        }

        public Cell<T> onApply(Function0<?> callback) {
            row.panel.component.addApplyCallback(callback);
            return this;
        }

        public Cell<T> onReset(Function0<?> callback) {
            row.panel.component.addResetCallback(callback);
            return this;
        }

        public Cell<T> onIsModified(Function0<Boolean> callback) {
            row.panel.component.addModifiedCallback(callback);
            return this;
        }

        private Cell<T> update() {
            ((GridBagLayout) row.component.getLayout()).setConstraints(wrapper == null ? component : wrapper, position);
            row.component.revalidate();
            return this;
        }
    }
}
