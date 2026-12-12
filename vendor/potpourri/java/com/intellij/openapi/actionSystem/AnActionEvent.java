package com.intellij.openapi.actionSystem;

import com.intellij.openapi.project.Project;
import java.util.Objects;

public final class AnActionEvent {
    private final DataContext context;
    private final Presentation presentation = new Presentation();

    private final UpdateSession updates = new UpdateSession() {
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

    public UpdateSession getUpdateSession() { return updates; }

    private enum Source { PICKER, TOOLBAR, CONTEXT_MENU }

    private final Source source;
    private final String place;
    private final java.awt.event.InputEvent input;

    public AnActionEvent(DataContext context) { this(context, "JzediActionPicker", null, Source.PICKER); }
    private AnActionEvent(DataContext context, String place, java.awt.event.InputEvent input, Source source) {
        this.source = source;
        this.context = context;
        this.place = place;
        this.input = input;
    }
    public static AnActionEvent createFromAnAction(AnAction action, java.awt.event.InputEvent input,
                                                    String place, DataContext context) {
        return create(action, input, place, context, Source.PICKER);
    }
    public static AnActionEvent forToolbar(AnAction action, String place, DataContext context) {
        return create(action, null, place, context, Source.TOOLBAR);
    }
    public static AnActionEvent forContextMenu(AnAction action, String place, DataContext context) {
        return create(action, null, place, context, Source.CONTEXT_MENU);
    }
    private static AnActionEvent create(AnAction action, java.awt.event.InputEvent input,
                                        String place, DataContext context, Source source) {
        var event = new AnActionEvent(context, place, input, source);
        event.presentation.copyFrom(action.getTemplatePresentation());
        return event;
    }
    public AnActionEvent forChild(AnAction action) {
        return create(action, input, place, context, source);
    }
    public boolean isFromActionToolbar() { return source == Source.TOOLBAR; }
    public boolean isFromContextMenu() { return source == Source.CONTEXT_MENU; }
    public String getPlace() { return place; }
    public java.awt.event.InputEvent getInputEvent() { return input; }
    public int getModifiers() { return input == null ? 0 : input.getModifiersEx(); }
    public ActionManager getActionManager() { return ActionManager.getInstance(); }
    public DataContext getDataContext() { return context; }
    public Presentation getPresentation() { return presentation; }
    public Project getProject() { return getData(CommonDataKeys.PROJECT); }
    public <T> T getData(DataKey<T> key) { return key.getData(context); }
    public <T> T getRequiredData(DataKey<T> key) {
        return Objects.requireNonNull(getData(key), "Unavailable data key: " + key.getName());
    }
}
