package potpourri;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.application.ServiceActionExecution;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** A single presentation of a context menu. Commands are valid only for this presentation. */
final class ServiceActionMenu {
    private static final int LIMIT = 128;
    private static final int MAX_DEPTH = 8;
    private static final int SEPARATOR = 0, ACTION = 1, GROUP = 2;
    static final int ICON_RECORD = 24;

    private record Entry(int kind, int command, String label, int flags, List<Entry> children) {}
    private record Path(Path parent, ActionGroup group, int position, boolean popup) {}
    private record Command(Path parent, int position, AnAction action, boolean enabled, int icon) {}

    final long token;
    private final ActionGroup root;
    private final Supplier<DataContext> context;
    private final List<Command> commands = new ArrayList<>();
    private final List<Entry> entries;
    private int visited;

    ServiceActionMenu(long token, ActionGroup root, Supplier<DataContext> context) {
        this(token, root, context, () -> true);
    }

    ServiceActionMenu(long token, ActionGroup root, Supplier<DataContext> context, BooleanSupplier isCurrent) {
        this.token = token;
        this.root = root;
        this.context = context;
        this.entries = prepare(isCurrent);
    }

    private List<Entry> prepare(BooleanSupplier isCurrent) {
        if (!isCurrent.getAsBoolean()) return List.of();
        var data = context.get();
        if (!isCurrent.getAsBoolean()) return List.of();
        var event = update(root, data);
        var presentation = event.getPresentation();
        return presentation.isVisible()
                ? compactSeparators(entries(root, event, data, null, presentation.isEnabled(), false, 0, isCurrent))
                : List.of();
    }

    private static AnActionEvent update(AnAction action, DataContext data) {
        var event = AnActionEvent.forContextMenu(action, ActionPlaces.SERVICES_POPUP, data);
        action.update(event);
        if (ServiceActionExecution.isRunning(action, event)) event.getPresentation().setEnabled(false);
        return event;
    }

    private List<Entry> entries(ActionGroup group, AnActionEvent groupEvent, DataContext data, Path path,
                                boolean ancestorsEnabled, boolean hideDisabled, int depth, BooleanSupplier isCurrent) {
        if (depth >= MAX_DEPTH || !isCurrent.getAsBoolean()) return List.of();
        boolean hideDisabledChildren = hideDisabled || Boolean.TRUE.equals(
                groupEvent.getPresentation().getClientProperty(ActionUtil.HIDE_DISABLED_CHILDREN));
        var result = new ArrayList<Entry>();
        var children = group.getChildren(groupEvent);
        for (int i = 0; i < children.length && visited < LIMIT && isCurrent.getAsBoolean(); i++) {
            visited++;
            var child = children[i];
            if (child instanceof Separator) {
                result.add(new Entry(SEPARATOR, -1, "", 0, List.of()));
                continue;
            }

            var event = update(child, data);
            var presentation = event.getPresentation();
            if (!presentation.isVisible()) continue;
            boolean enabled = ancestorsEnabled && presentation.isEnabled();
            if (hideDisabledChildren && !enabled) continue;
            String label = presentation.getText();
            if (label == null || label.isBlank()) label = presentation.getDescription();
            int flags = enabled ? 1 : 0;
            if (child instanceof Toggleable) flags |= Toggleable.isSelected(presentation) ? 6 : 2;
            if (child instanceof ActionGroup nested && !presentation.isPerformGroup()) {
                boolean popup = presentation.isPopupGroup();
                if (popup && depth + 1 >= MAX_DEPTH) continue;
                var subtree = entries(nested, event, data, new Path(path, nested, i, popup),
                        enabled, hideDisabledChildren, depth + 1, isCurrent);
                if (popup) {
                    subtree = compactSeparators(subtree);
                    if (subtree.isEmpty() && (hideDisabledChildren || presentation.isHideGroupIfEmpty())) continue;
                    result.add(new Entry(GROUP, -1, label == null || label.isBlank() ? "More actions" : label,
                            subtree.isEmpty() ? 0 : flags & 1, subtree));
                } else {
                    result.addAll(subtree);
                }
            } else {
                if (label == null || label.isBlank()) continue;
                int id = commands.size();
                commands.add(new Command(path, i, child, enabled, iconSymbol(presentation.getIcon())));
                result.add(new Entry(ACTION, id, label, flags, List.of()));
            }
        }
        return result;
    }

    // Only rendered menus have edges. Inline groups can separate commands in adjacent groups.
    private static List<Entry> compactSeparators(List<Entry> entries) {
        var compact = new ArrayList<Entry>();
        for (var entry : entries) {
            if (entry.kind() != SEPARATOR || (!compact.isEmpty() && compact.get(compact.size() - 1).kind() != SEPARATOR))
                compact.add(entry);
        }
        if (!compact.isEmpty() && compact.get(compact.size() - 1).kind() == SEPARATOR)
            compact.remove(compact.size() - 1);
        return compact;
    }

    private static AnAction childAt(ActionGroup group, AnActionEvent event, int position) {
        var children = group.getChildren(event);
        return position < children.length ? children[position] : null;
    }

    private AnActionEvent groupEvent(Path path, DataContext data, BooleanSupplier isCurrent) {
        if (!isCurrent.getAsBoolean()) return null;
        if (path == null) return available(root, data);
        var parent = groupEvent(path.parent(), data, isCurrent);
        if (parent == null || !isCurrent.getAsBoolean()
                || childAt(path.parent() == null ? root : path.parent().group(),
                        parent, path.position()) != path.group()
                || !isCurrent.getAsBoolean()) return null;
        var event = available(path.group(), data);
        return event == null || event.getPresentation().isPerformGroup()
                || event.getPresentation().isPopupGroup() != path.popup() ? null : event;
    }

    private static AnActionEvent available(AnAction action, DataContext data) {
        var event = update(action, data);
        return event.getPresentation().isEnabledAndVisible() ? event : null;
    }

    private boolean commandAtPath(Command command, DataContext data, BooleanSupplier isCurrent) {
        var group = command.parent() == null ? root : command.parent().group();
        var parentEvent = groupEvent(command.parent(), data, isCurrent);
        return parentEvent != null && isCurrent.getAsBoolean()
                && childAt(group, parentEvent, command.position()) == command.action()
                && isCurrent.getAsBoolean();
    }

    private static boolean canPerform(AnAction action, AnActionEvent event) {
        return event.getPresentation().isEnabledAndVisible()
                && (!(action instanceof ActionGroup) || event.getPresentation().isPerformGroup());
    }

    void invoke(int id, BooleanSupplier isCurrent) {
        if (id < 0 || id >= commands.size()) return;
        var command = commands.get(id);
        if (!command.enabled() || !isCurrent.getAsBoolean()) return;
        var data = context.get();
        if (!commandAtPath(command, data, isCurrent)) return;
        var action = command.action();
        var event = available(action, data);
        if (event == null || !canPerform(action, event) || !isCurrent.getAsBoolean()) return;
        ActionUtil.performAction(action, event, isCurrent, () -> {
            // A before-action listener can change the group or runtime without a Services reset.
            // Honor its presentation veto, then ask the provider what is live at that occurrence.
            if (!canPerform(action, event) || !commandAtPath(command, data, isCurrent)) return false;
            var latest = AnActionEvent.forContextMenu(action, ActionPlaces.SERVICES_POPUP, data);
            // This gesture already owns the in-flight slot. Recheck plugin state without its own busy mask.
            action.update(latest);
            return isCurrent.getAsBoolean() && canPerform(action, latest);
        });
    }

    private static int iconSymbol(javax.swing.Icon icon) {
        if (icon == com.intellij.icons.AllIcons.Actions.Suspend) return 1;
        if (icon == com.intellij.icons.AllIcons.Actions.Copy) return 2;
        return 0;
    }

    /** A bounded decoration of the menu with the same token; null keeps the legacy frame. */
    byte[] encodeIcons() throws IOException {
        int count = 0;
        for (var command : commands) if (command.icon() != 0) count++;
        if (count == 0) return null;
        var bytes = new ByteArrayOutputStream(Long.BYTES + 1 + 2 * count);
        try (var out = new DataOutputStream(bytes)) {
            out.writeLong(token);
            out.writeByte(count);
            for (int id = 0; id < commands.size(); id++) {
                int icon = commands.get(id).icon();
                if (icon == 0) continue;
                out.writeByte(id);
                out.writeByte(icon);
            }
        }
        return bytes.toByteArray();
    }

    byte[] encode() throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeLong(token);
            writeEntries(out, entries);
        }
        return bytes.toByteArray();
    }

    private static void writeEntries(DataOutputStream out, List<Entry> entries) throws IOException {
        out.writeShort(entries.size());
        for (var entry : entries) {
            out.writeByte(entry.kind());
            out.writeByte(entry.flags());
            out.writeInt(entry.command());
            String label = entry.label();
            if (label.length() > 200) label = label.substring(0, 200);
            byte[] data = label.getBytes(StandardCharsets.UTF_8);
            out.writeShort(data.length);
            out.write(data);
            if (entry.kind() == GROUP) writeEntries(out, entry.children());
        }
    }
}
