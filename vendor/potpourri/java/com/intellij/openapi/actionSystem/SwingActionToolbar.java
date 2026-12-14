package com.intellij.openapi.actionSystem;

import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.ex.CustomComponentAction;
import com.intellij.openapi.actionSystem.toolbarLayout.ToolbarLayoutStrategy;
import com.intellij.openapi.application.ServiceActionExecution;
import com.intellij.openapi.util.Key;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.swing.*;
import potpourri.ServiceActionUpdates;
import potpourri.WindowPool;

public class SwingActionToolbar extends JToolBar implements ActionToolbar {
    private final String place;
    private final ActionGroup root;
    private final boolean contextMenu;
    private JComponent target;
    private Object targetLifetime = new Object();
    private boolean rebuilding;
    private final Set<AbstractButton> dispatching = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<GroupPath, PopupOpening> openPopups = new HashMap<>();
    private Map<AnAction, JComponent> customComponents = new IdentityHashMap<>();
    private record GroupPath(ActionGroup group, GroupPath parent, int occurrence) {}
    private record Command(AnAction action, GroupPath path) {}
    private static final class PopupOpening {
        boolean dispatching;
    }
    private final Map<AbstractButton, Command> commands = new IdentityHashMap<>();
    private static final Key<DefaultActionGroup> RENDERED_POPUP = Key.create("potpourri.toolbar.renderedPopup");
    private final Map<GroupPath, DefaultActionGroup> renderedPopups = new IdentityHashMap<>();
    private int visited;
    private ToolbarLayoutStrategy layoutStrategy;
    private boolean reservePopupSpace;
    private final ToolbarLayoutStrategy swingLayout = new ToolbarLayoutStrategy() {
        @Override public List<Rectangle> calculateBounds(ActionToolbar toolbar) {
            var component = toolbar.getComponent();
            var insets = component.getInsets();
            var bounds = new ArrayList<Rectangle>();
            boolean horizontal = getOrientation() == HORIZONTAL;
            int x = insets.left, y = insets.top;
            for (Component child : component.getComponents()) {
                var size = child.getPreferredSize();
                if (child.isVisible()) {
                    int extra = horizontal
                            ? component.getHeight() - insets.top - insets.bottom - size.height
                            : component.getWidth() - insets.left - insets.right - size.width;
                    bounds.add(new Rectangle(x + (horizontal ? 0 : Math.max(0, extra / 2)),
                            y + (horizontal ? Math.max(0, extra / 2) : 0), size.width, size.height));
                    if (horizontal) x += size.width;
                    else y += size.height;
                } else {
                    bounds.add(new Rectangle());
                }
            }
            return bounds;
        }

        @Override public Dimension calcPreferredSize(ActionToolbar toolbar) {
            return SwingActionToolbar.super.getPreferredSize();
        }

        @Override public Dimension calcMinimumSize(ActionToolbar toolbar) {
            return SwingActionToolbar.super.getMinimumSize();
        }
    };

    protected SwingActionToolbar(String place, ActionGroup root, boolean horizontal) {
        this(place, root, horizontal, false);
    }

    protected SwingActionToolbar(String place, ActionGroup root, boolean horizontal, boolean contextMenu) {
        super(horizontal ? HORIZONTAL : VERTICAL);
        this.place = place;
        this.root = root;
        this.contextMenu = contextMenu;
        setFloatable(false);
    }

    public JComponent getComponent() { return this; }
    public ActionGroup getActionGroup() { return root; }
    public void setTargetComponent(JComponent target) {
        if (this.target == target) return;
        this.target = target;
        targetLifetime = new Object();
        openPopups.clear();
        renderedPopups.clear();
        customComponents.clear();
        commands.clear();
    }
    public void setLayoutPolicy(int policy) { putClientProperty("layoutPolicy", policy); }

    @Override public ToolbarLayoutStrategy getLayoutStrategy() {
        return layoutStrategy == null ? swingLayout : layoutStrategy;
    }

    @Override public void setLayoutStrategy(ToolbarLayoutStrategy strategy) {
        layoutStrategy = Objects.requireNonNull(strategy);
        revalidate();
        repaint();
    }

    @Override public void setReservePlaceAutoPopupIcon(boolean reserve) {
        reservePopupSpace = reserve;
        revalidate();
    }

    @Override public Dimension getPreferredSize() {
        var size = layoutStrategy == null ? super.getPreferredSize() : layoutStrategy.calcPreferredSize(this);
        return preferredWithReserve(size);
    }

    @Override public Dimension getMinimumSize() {
        var size = layoutStrategy == null ? super.getMinimumSize() : layoutStrategy.calcMinimumSize(this);
        return preferredWithReserve(size);
    }

    private Dimension preferredWithReserve(Dimension size) {
        if (!reservePopupSpace) return size;
        return getOrientation() == HORIZONTAL
                ? new Dimension(size.width + DEFAULT_MINIMUM_BUTTON_SIZE.width, size.height)
                : new Dimension(size.width, size.height + DEFAULT_MINIMUM_BUTTON_SIZE.height);
    }

    @Override public void doLayout() {
        if (layoutStrategy == null) {
            super.doLayout();
            return;
        }
        var bounds = layoutStrategy.calculateBounds(this);
        var children = getComponents();
        if (bounds.size() != children.length) throw new IllegalStateException("Toolbar layout returned an invalid number of bounds");
        for (int i = 0; i < children.length; i++) children[i].setBounds(bounds.get(i));
    }

    private DataContext snapshot() {
        return com.intellij.ide.DataManager.getInstance().getDataContext(target == null ? this : target);
    }

    private AnActionEvent event(AnAction action, DataContext context) {
        return contextMenu ? AnActionEvent.forContextMenu(action, place, context)
                : AnActionEvent.forToolbar(action, place, context);
    }

    private AnActionEvent updateAction(AnAction action, DataContext context, ServiceActionUpdates updates) {
        var event = updates.update(action, context);
        if (ServiceActionExecution.isRunning(action, event)) event.getPresentation().setEnabled(false);
        return event;
    }

    private BooleanSupplier ownerGuard(DataContext data) {
        var owner = WindowPool.callerWindowOwner();
        var project = CommonDataKeys.PROJECT.getData(data);
        var window = PlatformDataKeys.TOOL_WINDOW.getData(data);
        var selection = ServiceActionExecution.CONFIRMATION_SELECTION.getData(data);
        return () -> (project == null || !project.isDisposed())
                && (window == null || !window.isDisposed() && window.isVisible())
                && (owner == null || !WindowPool.isWindowDisposed(owner)
                    && (project == null || WindowPool.windowProjectOf(owner) == project))
                && (selection == null || selection.getAsBoolean());
    }

    public void updateActionsImmediately() {
        if (rebuilding || WindowPool.isWindowDisposed(WindowPool.callerWindowOwner())) return;
        rebuilding = true;
        var lifetime = targetLifetime;
        try {
            removeAll();
            commands.clear();
            renderedPopups.clear();
            visited = 0;
            var previousComponents = customComponents;
            customComponents = new IdentityHashMap<>();
            var renderedOpenings = new HashSet<GroupPath>();
            var data = snapshot();
            var owner = ownerGuard(data);
            var updates = new ServiceActionUpdates(
                    () -> targetLifetime == lifetime && owner.getAsBoolean(), this::event);
            append(root, data, true, 0, null, 0, previousComponents, renderedOpenings, updates);
            updates.requireCurrent();
            openPopups.keySet().retainAll(renderedOpenings);
        } catch (CancellationException retired) {
            removeAll();
            commands.clear();
            renderedPopups.clear();
            customComponents.clear();
        } finally {
            rebuilding = false;
            revalidate();
            repaint();
        }
    }

    // A combo factory may allocate new actions for every opening. Validate the
    // live contents of this opening, never the children of a second factory call.
    public static AnAction[] popupChildren(DefaultActionGroup popup, AnActionEvent event) {
        var children = popup.getChildren(event);
        if (event != null) event.getPresentation().putClientProperty(RENDERED_POPUP, popup);
        return children;
    }

    private boolean pathAvailable(AnAction child, int occurrence, GroupPath path, DataContext context,
                                  ServiceActionUpdates updates) {
        if (path == null) return child == root;
        if (!pathAvailable(path.group(), path.occurrence(), path.parent(), context, updates)) return false;
        AnActionEvent group = updateAction(path.group(), context, updates);
        if (!group.getPresentation().isEnabledAndVisible()) return false;
        var popup = renderedPopups.get(path);
        var members = popup == null ? updates.children(path.group(), group) : updates.children(popup, group);
        for (AnAction member : members) {
            if (member == child && --occurrence == 0) return true;
        }
        return false;
    }

    // A provider reset can leave the details toolbar intact. Only an unambiguous,
    // unchanged command on that exact toolbar may survive the reset.
    public final boolean retainsCommand(AbstractButton button) {
        var command = commands.get(button);
        var lifetime = targetLifetime;
        if (contextMenu || command == null || !ownsButton(button, lifetime, null, null)
                || WindowPool.isWindowDisposed(WindowPool.callerWindowOwner())) return false;
        var context = snapshot();
        var owner = ownerGuard(context);
        var updates = new ServiceActionUpdates(
                () -> ownsButton(button, lifetime, null, null) && owner.getAsBoolean(), this::event);
        try {
            AnAction child = command.action();
            for (var path = command.path(); path != null; path = path.parent()) {
                var group = updateAction(path.group(), context, updates);
                if (!group.getPresentation().isEnabledAndVisible()) return false;
                int matches = 0;
                for (var member : updates.children(path.group(), group)) {
                    if (member == child) matches++;
                }
                if (matches != 1) return false;
                child = path.group();
            }
            var current = updateAction(command.action(), context, updates).getPresentation();
            return child == root && current.isEnabledAndVisible()
                    && Objects.equals(button.getText(), current.getText())
                    && ownsButton(button, lifetime, null, null) && commands.get(button) == command;
        } catch (CancellationException retired) {
            return false;
        }
    }

    private GroupPath popupOwner(GroupPath path) {
        GroupPath owner = null;
        for (; path != null; path = path.parent()) {
            if (openPopups.containsKey(path)) owner = path;
        }
        return owner;
    }

    private void dismissPopup(GroupPath owner) {
        openPopups.keySet().removeIf(path -> {
            for (; path != null; path = path.parent()) {
                if (owner.equals(path)) return true;
            }
            return false;
        });
    }

    private boolean ownsButton(AbstractButton button, Object lifetime, GroupPath owner, PopupOpening opening) {
        return !rebuilding && targetLifetime == lifetime && button.getParent() == this
                && button.isEnabled() && isEnabled() && isVisible()
                && (owner == null || openPopups.get(owner) == opening);
    }

    private void append(AnAction action, DataContext context, boolean enabled, int depth, GroupPath path,
                        int occurrence, Map<AnAction, JComponent> previousComponents,
                        Set<GroupPath> renderedOpenings, ServiceActionUpdates updates) {
        updates.requireCurrent();
        if (depth > 32 || ++visited > 512) throw new IllegalStateException("Toolbar expansion limit reached");
        if (action instanceof com.intellij.openapi.actionSystem.Separator) { addSeparator(); return; }
        AnActionEvent event;
        try {
            event = updateAction(action, context, updates);
        } catch (LinkageError unavailable) {
            String name = action.getTemplatePresentation().getText();
            if (name == null || name.isBlank()) name = action.getClass().getName();
            var disabled = new JButton(name + " · Unavailable (" + unavailable + ")");
            disabled.setEnabled(false);
            add(disabled);
            return;
        }
        var presentation = event.getPresentation();
        if (!presentation.isVisible()) return;
        enabled &= presentation.isEnabled();
        if (action instanceof CustomComponentAction custom) {
            var component = previousComponents.remove(action);
            if (component == null) component = custom.createCustomComponent(presentation, place);
            custom.updateCustomComponent(component, presentation);
            component.setEnabled(enabled);
            customComponents.put(action, component);
            add(component);
            return;
        }
        boolean performGroup = depth > 0 && presentation.isPerformGroup();
        boolean popup = action instanceof ActionGroup && depth > 0 && presentation.isPopupGroup();
        var groupPath = action instanceof ActionGroup group ? new GroupPath(group, path, occurrence) : null;
        if (!(action instanceof ActionGroup) || popup || performGroup) {
            String label = presentation.getText();
            if (label == null || label.isBlank()) label = presentation.getDescription();
            if ((label == null || label.isBlank()) && popup) label = "More actions";
            if (label == null || label.isBlank()) label = event.getActionManager().getId(action);
            if (label == null || label.isBlank()) label = action.getClass().getSimpleName();
            if (label.isBlank()) label = action.getClass().getName();
            AbstractButton button;
            if (action instanceof Toggleable) {
                button = new JToggleButton(label, presentation.getIcon(), Toggleable.isSelected(presentation));
            } else {
                button = new JButton(label, presentation.getIcon());
            }
            button.setEnabled(enabled);
            button.setToolTipText(presentation.getDescription());
            if (!contextMenu && enabled && !(action instanceof Toggleable) && groupPath == null
                    && label.equals(presentation.getText())) {
                commands.put(button, new Command(action, path));
            }
            var lifetime = targetLifetime;
            var owner = popupOwner(path);
            var opening = openPopups.get(owner);
            button.addActionListener(ignored ->
                    dispatch(button, lifetime, owner, opening, action, occurrence, path, groupPath));
            add(button);
        }
        boolean openPopup = popup && enabled && openPopups.containsKey(groupPath);
        if (action instanceof ActionGroup group && !performGroup && (!popup || openPopup)) {
            if (openPopup) renderedOpenings.add(groupPath);
            var siblings = new IdentityHashMap<AnAction, Integer>();
            var children = updates.children(group, event);
            var rendered = presentation.getClientProperty(RENDERED_POPUP);
            if (rendered != null) {
                renderedPopups.put(groupPath, rendered);
                presentation.putClientProperty(RENDERED_POPUP, null);
            }
            for (var child : children) {
                var duplicate = siblings.merge(child, 1, Integer::sum);
                append(child, context, enabled, depth + 1, groupPath, duplicate,
                       previousComponents, renderedOpenings, updates);
            }
        }
    }

    private void dispatch(AbstractButton button, Object lifetime, GroupPath popupOwner, PopupOpening opening,
                          AnAction action, int occurrence, GroupPath path, GroupPath groupPath) {
        if (!ownsButton(button, lifetime, popupOwner, opening)
                || WindowPool.isWindowDisposed(WindowPool.callerWindowOwner())
                || opening != null && opening.dispatching || !dispatching.add(button)) return;
        if (opening != null) opening.dispatching = true;
        BooleanSupplier refreshOwner = () -> false;
        try {
            var data = snapshot();
            var owner = ownerGuard(data);
            refreshOwner = owner;
            var current = (BooleanSupplier) () -> ownsButton(button, lifetime, popupOwner, opening)
                    && owner.getAsBoolean();
            var updates = new ServiceActionUpdates(current, this::event);
            if (!pathAvailable(action, occurrence, path, data, updates)) return;
            var bodyData = new AtomicReference<>(data);
            DataContext dispatchData = key -> bodyData.get().getData(key);
            var candidate = updateAction(action, dispatchData, updates);
            var presentation = candidate.getPresentation();
            if (!presentation.isEnabledAndVisible() || !current.getAsBoolean()) return;
            if (groupPath != null && !presentation.isPerformGroup()) {
                if (presentation.isPopupGroup()) {
                    if (openPopups.containsKey(groupPath)) dismissPopup(groupPath);
                    else openPopups.put(groupPath, new PopupOpening());
                }
                return;
            }

            var event = candidate;
            if (action.getActionUpdateThread() == ActionUpdateThread.BGT) {
                event = event(action, dispatchData);
                event.getPresentation().copyFrom(presentation);
            }
            var dispatched = event;
            var project = dispatched.getProject();
            var result = ActionUtil.performAction(action, dispatched, current, () -> {
                if (!current.getAsBoolean() || !canPerform(action, dispatched)) return false;
                try {
                    var latestData = snapshot();
                    if (CommonDataKeys.PROJECT.getData(latestData) != project
                            || !pathAvailable(action, occurrence, path, latestData, updates)) return false;
                    // The click already owns its busy slot. Ask the provider for current availability.
                    var latest = updates.update(action, latestData);
                    if (!current.getAsBoolean() || !canPerform(action, latest)) return false;
                    bodyData.set(latestData);
                    return true;
                } catch (CancellationException retired) {
                    return false;
                }
            });
            if (result == AnActionResult.PERFORMED && opening != null
                    && !(action instanceof Toggleable) && openPopups.get(popupOwner) == opening)
                dismissPopup(popupOwner);
        } catch (CancellationException retired) {
            // An update from an expired owner cannot become a fresh click.
        } finally {
            dispatching.remove(button);
            if (opening != null) opening.dispatching = false;
            if (targetLifetime == lifetime && isEnabled() && isVisible() && refreshOwner.getAsBoolean())
                updateActionsImmediately();
        }
    }

    private static boolean canPerform(AnAction action, AnActionEvent event) {
        return event.getPresentation().isEnabledAndVisible()
                && (!(action instanceof ActionGroup) || event.getPresentation().isPerformGroup());
    }
}
