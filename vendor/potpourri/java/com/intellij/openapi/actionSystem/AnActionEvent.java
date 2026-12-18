package com.intellij.openapi.actionSystem;

import com.intellij.ide.DataManager;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import java.awt.event.InputEvent;
import java.util.Objects;

public class AnActionEvent {
    private final DataContext context;
    private final Presentation presentation;

    private UpdateSession updates = new UpdateSession() {
        private final java.util.Map<AnAction, Presentation> presentations = new java.util.IdentityHashMap<>();

        @Override public Presentation presentation(AnAction action) {
            var existing = presentations.get(action);
            if (existing != null) return existing;
            var event = forChild(action);
            var result = event.getPresentation();
            action.update(event);
            presentations.put(action, result);
            return result;
        }

        @Override public Iterable<AnAction> expandedChildren(ActionGroup group) {
            var children = new java.util.ArrayList<AnAction>();
            var groups = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<ActionGroup, Boolean>());
            collect(group, children, groups, 0);
            return children;
        }

        private void collect(ActionGroup group, java.util.List<AnAction> children,
                             java.util.Set<ActionGroup> groups, int depth) {
            if (depth >= 32 || !groups.add(group)) return;
            for (var child : group.getChildren(forChild(group))) {
                if (children.size() >= 512) throw new IllegalStateException("Action expansion exceeds display limits");
                if (child instanceof ActionGroup nested && !nested.isPopup()) collect(nested, children, groups, depth + 1);
                else children.add(child);
            }
            groups.remove(group);
        }
    };

    public final UpdateSession getUpdateSession() { return updates; }
    public final void setUpdateSession(UpdateSession updates) { this.updates = Objects.requireNonNull(updates); }

    private final ActionUiKind kind;
    private final String place;
    private final InputEvent input;
    private final int modifiers;
    private final ActionManager manager;
    private final ApplicationManager owner;

    public AnActionEvent(DataContext context) {
        this(context, new Presentation(), "JzediActionPicker", ActionUiKind.NONE, null, 0, ActionManager.getInstance());
    }

    public AnActionEvent(InputEvent input, DataContext context, String place, Presentation presentation,
                         ActionManager manager, int modifiers) {
        this(context, presentation, place, ActionUiKind.NONE, input, modifiers, manager);
    }

    public AnActionEvent(InputEvent input, DataContext context, String place, Presentation presentation,
                         ActionManager manager, int modifiers, boolean contextMenu, boolean toolbar) {
        this(context, presentation, place, kind(contextMenu, toolbar), input, modifiers, manager);
    }

    public AnActionEvent(DataContext context, Presentation presentation, String place, ActionUiKind kind,
                         InputEvent input, int modifiers, ActionManager manager) {
        this(context, presentation, place, kind, input, modifiers, manager, (ApplicationManager) ApplicationManager.getApplication());
    }

    private AnActionEvent(DataContext context, Presentation presentation, String place, ActionUiKind kind,
                          InputEvent input, int modifiers, ActionManager manager, ApplicationManager owner) {
        this.context = Objects.requireNonNull(context);
        this.presentation = Objects.requireNonNull(presentation);
        this.place = Objects.requireNonNull(place);
        this.kind = Objects.requireNonNull(kind);
        this.input = input;
        this.modifiers = modifiers;
        this.manager = Objects.requireNonNull(manager);
        this.owner = owner;
    }

    private static ActionUiKind kind(boolean contextMenu, boolean toolbar) {
        if (contextMenu) return ActionUiKind.POPUP;
        return toolbar ? ActionUiKind.TOOLBAR : ActionUiKind.NONE;
    }

    public static AnActionEvent createFromAnAction(AnAction action, InputEvent input, String place, DataContext context) {
        return createEvent(action, context, null, place, ActionUiKind.NONE, input);
    }

    public static AnActionEvent createFromDataContext(String place, Presentation presentation, DataContext context) {
        return createEvent(context, presentation, place, ActionUiKind.NONE, null);
    }

    public static AnActionEvent createFromInputEvent(AnAction action, InputEvent input, String place) {
        Objects.requireNonNull(input);
        return createFromAnAction(action, input, place, DataManager.getInstance().getDataContext(input.getComponent()));
    }

    public static AnActionEvent createFromInputEvent(InputEvent input, String place, Presentation presentation, DataContext context) {
        return createEvent(context, presentation, place, ActionUiKind.NONE, input);
    }

    public static AnActionEvent createFromInputEvent(InputEvent input, String place, Presentation presentation, DataContext context,
                                                    boolean contextMenu, boolean toolbar) {
        return createEvent(context, presentation, place, kind(contextMenu, toolbar), input);
    }

    public static AnActionEvent createEvent(AnAction action, DataContext context, Presentation presentation, String place,
                                           ActionUiKind kind, InputEvent input) {
        var event = createEvent(context, presentation == null ? action.getTemplatePresentation().clone() : presentation,
                place, kind, input);
        event.setInjectedContext(action.isInInjectedContext());
        return event;
    }

    @SuppressWarnings("deprecation")
    public static AnActionEvent createEvent(DataContext context, Presentation presentation, String place, ActionUiKind kind,
                                           InputEvent input) {
        return new AnActionEvent(context, presentation == null ? new Presentation() : presentation, place, kind, input,
                input == null ? 0 : input.getModifiers(), ActionManager.getInstance());
    }

    public static AnActionEvent forToolbar(AnAction action, String place, DataContext context) {
        return createEvent(action, context, null, place, ActionUiKind.TOOLBAR, null);
    }

    public static AnActionEvent forContextMenu(AnAction action, String place, DataContext context) {
        return createEvent(action, context, null, place, ActionUiKind.POPUP, null);
    }

    public AnActionEvent forChild(AnAction action) {
        var child = new AnActionEvent(context, action.getTemplatePresentation().clone(), place, kind, input, modifiers, manager, owner);
        child.setInjectedContext(action.isInInjectedContext());
        return child;
    }

    public final AnActionEvent withDataContext(DataContext context) {
        if (context == this.context) return this;
        var copy = new AnActionEvent(context, presentation, place, kind, input, modifiers, manager, owner);
        copy.setUpdateSession(updates);
        return copy;
    }

    public interface InjectedDataContextSupplier {
        DataContext getInjectedDataContext();
    }

    public static DataContext getInjectedDataContext(DataContext context) {
        Objects.requireNonNull(context);
        if (context == DataContext.EMPTY_CONTEXT) return context;
        if (context instanceof InjectedDataContextSupplier supplier) return supplier.getInjectedDataContext();
        return new CustomizedDataContext(context, true);
    }

    public final boolean isFromActionToolbar() { return kind instanceof ActionUiKind.Toolbar; }
    public final boolean isFromContextMenu() { return kind instanceof ActionUiKind.Popup && !isFromMainMenu() && !isFromSearchPopup(); }
    public final boolean isFromMainMenu() { return kind instanceof ActionUiKind.Popup popup && popup.isMainMenu(); }
    public final boolean isFromSearchPopup() { return kind instanceof ActionUiKind.Popup popup && popup.isSearchPopup(); }
    public final ActionUiKind getUiKind() { return kind; }
    public final String getPlace() { return place; }
    public final InputEvent getInputEvent() { return input; }
    public final int getModifiers() { return modifiers; }
    public final ActionManager getActionManager() { return manager; }
    public final DataContext getDataContext() { return isInInjectedContext() ? getInjectedDataContext(context) : context; }
    public final void setInjectedContext(boolean value) { presentation.setPreferInjectedPsi(value); }
    public final boolean isInInjectedContext() { return presentation.isPreferInjectedPsi(); }
    public final Presentation getPresentation() { return presentation; }
    public final Project getProject() { return getData(CommonDataKeys.PROJECT); }
    public final <T> T getData(DataKey<T> key) { return key.getData(getDataContext()); }
    public final <T> T getRequiredData(DataKey<T> key) {
        return Objects.requireNonNull(getData(key), "Unavailable data key: " + key.getName());
    }

    public final kotlinx.coroutines.CoroutineScope getCoroutineScope() { return owner.actionCoroutineScope(); }
}
