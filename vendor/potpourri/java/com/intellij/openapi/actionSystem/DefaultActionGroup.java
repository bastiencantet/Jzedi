package com.intellij.openapi.actionSystem;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

public class DefaultActionGroup extends ActionGroup {
    private final List<AnAction> children = new ArrayList<>();

    public DefaultActionGroup() {}
    public DefaultActionGroup(AnAction... actions) { addAll(actions); }
    public DefaultActionGroup(List<? extends AnAction> actions) { addAll(actions); }
    public DefaultActionGroup(String name, boolean popup) { super(name, popup); }
    public DefaultActionGroup(Supplier<String> name, boolean popup) { super(name, popup); }
    public DefaultActionGroup(String name, List<? extends AnAction> actions) {
        this(name, false);
        addAll(actions);
    }
    public DefaultActionGroup(Supplier<String> name, List<? extends AnAction> actions) {
        this(name, false);
        addAll(actions);
    }

    public static DefaultActionGroup createPopupGroup(Supplier<String> name) {
        return new DefaultActionGroup(name, true);
    }
    public static DefaultActionGroup createFlatGroup(Supplier<String> name) {
        return new DefaultActionGroup(name, false);
    }
    public final synchronized void add(AnAction action) {
        if (action == this) throw new IllegalArgumentException("A group cannot contain itself");
        if (!(action instanceof Separator)) children.remove(action);
        children.add(Objects.requireNonNull(action));
    }
    public final void addAll(AnAction... actions) { for (var action : actions) add(action); }
    public final void addAll(Collection<? extends AnAction> actions) { actions.forEach(this::add); }
    public final void addAll(ActionGroup group) { addAll(group.getChildren(null)); }
    public final void addSeparator() { add(Separator.getInstance()); }
    public void addSeparator(String text) { add(Separator.create(text)); }
    public final synchronized void remove(AnAction action) { children.remove(action); }
    public final synchronized void removeAll() { children.clear(); }
    public synchronized boolean containsAction(AnAction action) { return children.contains(action); }
    public final synchronized int getChildrenCount() { return children.size(); }
    public final synchronized AnAction[] getChildActionsOrStubs() { return children.toArray(AnAction[]::new); }
    @Override public AnAction[] getChildren(AnActionEvent event) { return getChildActionsOrStubs(); }
}
