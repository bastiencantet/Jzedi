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

    private record Entry(int kind, int command, String label, int flags, List<Entry> children) {}
    private record Path(Path parent, ActionGroup group, int position) {}
    private record Command(Path parent, int position, AnAction action, boolean enabled) {}

    final long token;
    private final ActionGroup root;
    private final Supplier<DataContext> context;
    private final List<Command> commands = new ArrayList<>();
    private final List<Entry> entries;
    private int visited;

    ServiceActionMenu(long token, ActionGroup root, Supplier<DataContext> context) {
        this.token = token;
        this.root = root;
        this.context = context;
        var data = context.get();
        var event = update(root, data);
        var presentation = event.getPresentation();
        entries = presentation.isVisible() ? entries(root, event, data, null, presentation.isEnabled(), false, 0) : List.of();
    }

    private static AnActionEvent update(AnAction action, DataContext data) {
        var event = AnActionEvent.forContextMenu(action, ActionPlaces.SERVICES_POPUP, data);
        action.update(event);
        if (ServiceActionExecution.isRunning(action, event)) event.getPresentation().setEnabled(false);
        return event;
    }

    private List<Entry> entries(ActionGroup group, AnActionEvent groupEvent, DataContext data, Path path,
                                boolean ancestorsEnabled, boolean hideDisabled, int depth) {
        if (depth >= MAX_DEPTH) return List.of();
        boolean hideDisabledChildren = hideDisabled || Boolean.TRUE.equals(
                groupEvent.getPresentation().getClientProperty(ActionUtil.HIDE_DISABLED_CHILDREN));
        var result = new ArrayList<Entry>();
        var children = group.getChildren(groupEvent);
        for (int i = 0; i < children.length && visited < LIMIT; i++) {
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
                var subtree = entries(nested, event, data, new Path(path, nested, i), enabled, hideDisabledChildren, depth + 1);
                if (popup) {
                    if (subtree.isEmpty() && (hideDisabledChildren || presentation.isHideGroupIfEmpty())) continue;
                    result.add(new Entry(GROUP, -1, label == null || label.isBlank() ? "More actions" : label,
                            subtree.isEmpty() ? 0 : flags & 1, subtree));
                } else {
                    result.addAll(subtree);
                }
            } else {
                if (label == null || label.isBlank()) continue;
                int id = commands.size();
                commands.add(new Command(path, i, child, enabled));
                result.add(new Entry(ACTION, id, label, flags, List.of()));
            }
        }
        // Avoid empty sections, including after invisible children were removed.
        var compact = new ArrayList<Entry>();
        for (var entry : result) {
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

    private AnActionEvent groupEvent(Path path, DataContext data) {
        if (path == null) return available(root, data);
        var parent = groupEvent(path.parent(), data);
        if (parent == null || childAt(path.parent() == null ? root : path.parent().group(),
                parent, path.position()) != path.group()) return null;
        var event = available(path.group(), data);
        return event == null || event.getPresentation().isPerformGroup() ? null : event;
    }

    private static AnActionEvent available(AnAction action, DataContext data) {
        var event = update(action, data);
        return event.getPresentation().isEnabledAndVisible() ? event : null;
    }

    void invoke(int id, BooleanSupplier isCurrent) {
        if (id < 0 || id >= commands.size()) return;
        var command = commands.get(id);
        if (!command.enabled()) return;
        var data = context.get();
        var group = command.parent() == null ? root : command.parent().group();
        var parentEvent = groupEvent(command.parent(), data);
        if (parentEvent == null || childAt(group, parentEvent, command.position()) != command.action()) return;
        var event = available(command.action(), data);
        if (event != null && isCurrent.getAsBoolean()
                && (!(command.action() instanceof ActionGroup) || event.getPresentation().isPerformGroup()))
            ActionUtil.performAction(command.action(), event);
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
