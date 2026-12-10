package com.intellij.openapi.ui;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DataProvider;
import com.intellij.openapi.actionSystem.DataSink;
import com.intellij.openapi.actionSystem.SwingActionToolbar;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.util.Key;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.switcher.QuickActionProvider;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.JToolBar;
import javax.swing.SwingConstants;
import javax.swing.UIManager;

public class SimpleToolWindowPanel extends JBPanel<SimpleToolWindowPanel>
        implements DataProvider, UiDataProvider, QuickActionProvider {
    public static final Key<Boolean> SCROLLED_STATE = Key.create("ScrolledState");

    protected boolean myVertical;
    private final boolean borderless;
    private boolean provideQuickActions = true;
    private JComponent toolbar;
    private JComponent content;

    public SimpleToolWindowPanel(boolean vertical) {
        this(vertical, false);
    }

    public SimpleToolWindowPanel(boolean vertical, boolean borderless) {
        super(new BorderLayout(vertical ? 0 : 1, vertical ? 1 : 0));
        myVertical = vertical;
        this.borderless = borderless;
    }

    public boolean isVertical() {
        return myVertical;
    }

    public void setVertical(boolean vertical) {
        if (myVertical == vertical) return;
        myVertical = vertical;
        BorderLayout layout = (BorderLayout) getLayout();
        layout.setHgap(vertical ? 0 : 1);
        layout.setVgap(vertical ? 1 : 0);
        if (toolbar != null) {
            remove(toolbar);
            addToolbar();
        }
        revalidate();
        repaint();
    }

    public boolean isToolbarVisible() {
        return toolbar != null && toolbar.isVisible();
    }

    public JComponent getToolbar() {
        return toolbar;
    }

    public void setToolbar(JComponent component) {
        if (toolbar != null) remove(toolbar);
        toolbar = component;
        if (toolbar != null) addToolbar();
        revalidate();
        repaint();
    }

    private void addToolbar() {
        if (toolbar instanceof JToolBar swingToolbar) {
            swingToolbar.setOrientation(myVertical ? SwingConstants.HORIZONTAL : SwingConstants.VERTICAL);
        }
        add(toolbar, myVertical ? BorderLayout.NORTH : BorderLayout.WEST);
    }

    @Override
    public JComponent getComponent() {
        return this;
    }

    public JComponent getContent() {
        return content;
    }

    public void setContent(JComponent component) {
        if (content != null) {
            content.putClientProperty(SCROLLED_STATE, null);
            remove(content);
        }
        content = component;
        if (content != null) {
            if (borderless) removeScrollBorders(content);
            add(content, BorderLayout.CENTER);
        }
        revalidate();
        repaint();
    }

    private static void removeScrollBorders(Component component) {
        if (component instanceof JScrollPane scrollPane) {
            scrollPane.setBorder(BorderFactory.createEmptyBorder());
        } else if (component instanceof Container container) {
            for (Component child : container.getComponents()) removeScrollBorders(child);
        }
    }

    public SimpleToolWindowPanel setProvideQuickActions(boolean provide) {
        provideQuickActions = provide;
        return this;
    }

    @Override
    public Object getData(String dataId) {
        return provideQuickActions && KEY.is(dataId) ? this : null;
    }

    @Override
    public void uiDataSnapshot(DataSink sink) {
        if (provideQuickActions) sink.set(KEY, this);
    }

    @Override
    public List<AnAction> getActions(boolean originalProvider) {
        return collectActions(toolbar);
    }

    public static List<AnAction> collectActions(JComponent component) {
        List<AnAction> actions = new ArrayList<>();
        if (component != null) collectToolbarGroups(component, actions);
        return List.copyOf(actions);
    }

    private static void collectToolbarGroups(Component component, List<AnAction> actions) {
        if (component instanceof SwingActionToolbar actionToolbar) {
            actions.add(actionToolbar.getActionGroup());
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) collectToolbarGroups(child, actions);
        }
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (!isToolbarVisible() || content == null || !content.isVisible()) return;
        Color separator = UIManager.getColor("Separator.foreground");
        if (separator == null) return;
        Color previous = graphics.getColor();
        graphics.setColor(separator);
        if (myVertical) {
            int y = toolbar.getY() + toolbar.getHeight();
            graphics.drawLine(content.getX(), y, content.getX() + content.getWidth() - 1, y);
        } else {
            int x = toolbar.getX() + toolbar.getWidth();
            graphics.drawLine(x, content.getY(), x, content.getY() + content.getHeight() - 1);
        }
        graphics.setColor(previous);
    }
}
