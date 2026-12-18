package com.intellij.openapi.actionSystem;

import com.intellij.openapi.extensions.PluginId;
import java.io.ByteArrayInputStream;
import java.util.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;

/** A window worker keeps descriptor metadata separate from instantiated actions. */
final class DescriptorActions {
    private final ClassLoader loader;
    private record Placement(Element action, String anchor, String relative) {}

    private final Map<String, Element> entries = new LinkedHashMap<>();
    private final Map<String, List<Placement>> placements = new LinkedHashMap<>();
    private final Set<String> resolving = new HashSet<>();
    private PluginId owner;

    DescriptorActions(ClassLoader loader) {
        this.loader = loader;
        try (var stream = loader.getResourceAsStream("META-INF/plugin.xml")) {
            if (stream == null) return;
            byte[] xml = stream.readNBytes(1048577);
            if (xml.length > 1048576) throw new IllegalArgumentException("Descriptor too large");
            var factory = DocumentBuilderFactory.newDefaultInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setAttribute("http://www.oracle.com/xml/jaxp/properties/maxElementDepth", "64");
            var root = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml)).getDocumentElement();
            var modules = new LinkedHashMap<String, Element>();
            for (var node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (!(node instanceof Element element)) continue;
                switch (element.getTagName()) {
                    case "id" -> owner = PluginId.getId(element.getTextContent().strip());
                    case "name" -> { if (owner == null) owner = PluginId.getId(element.getTextContent().strip()); }
                    case "actions" -> index(element);
                    case "content" -> {
                        for (var child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
                            if (!(child instanceof Element module) || !"module".equals(module.getTagName())) continue;
                            String name = module.getAttribute("name");
                            if (!name.matches("[a-zA-Z0-9_.-]{1,512}")) continue;
                            modules.putIfAbsent(name, module);
                            if (modules.size() > 512) throw new IllegalArgumentException("Too many modules");
                        }
                    }
                }
            }
            int budget = 8 * 1024 * 1024;
            for (var module : modules.entrySet()) {
                var declaration = module.getValue();
                if (remoteRole(declaration.getAttribute("required-if-available"))) continue;
                boolean needsActivation = declaration.hasAttribute("required-if-available")
                        || !declaration.hasAttribute("loading") || "optional".equals(declaration.getAttribute("loading"));
                if (needsActivation
                        && !"true".equals(com.intellij.openapi.application.ApplicationManager
                                .declaredValueForLoader(loader, "@activeContentModule:" + module.getKey()))) continue;
                byte[] data;
                try (var source = loader.getResourceAsStream(module.getKey() + ".xml")) {
                    if (source != null) data = source.readNBytes(Math.min(1048576, budget) + 1);
                    else {
                        String embedded = module.getValue().getTextContent().strip();
                        if (!embedded.startsWith("<idea-plugin")) continue;
                        data = embedded.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    }
                }
                if (data.length > 1048576 || data.length > budget)
                    throw new IllegalArgumentException("Module descriptor exceeds size limit");
                budget -= data.length;
                var descriptor = factory.newDocumentBuilder().parse(new ByteArrayInputStream(data)).getDocumentElement();
                if (!"idea-plugin".equals(descriptor.getTagName()) || requiresFrontend(descriptor)) continue;
                for (var child = descriptor.getFirstChild(); child != null; child = child.getNextSibling())
                    if (child instanceof Element e && "actions".equals(e.getTagName())) index(e);
            }
            var fragments = new LinkedHashSet<String>();
            for (var node : children(root)) {
                if (!"depends".equals(node.getTagName()) || !"true".equals(node.getAttribute("optional"))) continue;
                String file = node.getAttribute("config-file");
                if ("true".equals(com.intellij.openapi.application.ApplicationManager
                        .declaredValueForLoader(loader, "@activeLegacyFragment:" + file))) fragments.add(file);
            }
            for (String file : fragments) {
                try (var source = loader.getResourceAsStream("META-INF/" + file)) {
                    if (source == null) throw new IllegalArgumentException("Optional descriptor disappeared: " + file);
                    byte[] data = source.readNBytes(Math.min(1048576, budget) + 1);
                    if (data.length > 1048576 || data.length > budget)
                        throw new IllegalArgumentException("Optional descriptor exceeds size limit");
                    budget -= data.length;
                    var descriptor = factory.newDocumentBuilder().parse(new ByteArrayInputStream(data)).getDocumentElement();
                    for (var child : children(descriptor))
                        if ("actions".equals(child.getTagName())) index(child);
                }
            }
        } catch (Exception error) {
            throw new IllegalArgumentException("Cannot read window actions", error);
        }
    }

    private static boolean remoteRole(String module) {
        return "intellij.platform.frontend".equals(module) || "intellij.platform.frontend.split".equals(module);
    }

    private static boolean requiresFrontend(Element root) {
        for (var node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (!(node instanceof Element deps) || !"dependencies".equals(deps.getTagName())) continue;
            for (var child = deps.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof Element module && "module".equals(module.getTagName())
                        && remoteRole(module.getAttribute("name"))
                        && !"true".equals(module.getAttribute("optional"))) return true;
            }
        }
        return false;
    }

    private static List<Element> children(Element parent) {
        var children = new ArrayList<Element>();
        for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) children.add(element);
        }
        return children;
    }

    private static boolean actionEntry(Element element) {
        return switch (element.getTagName()) {
            case "action", "group", "reference", "separator" -> true;
            default -> false;
        };
    }

    private void index(Element parent) {
        for (var element : children(parent)) {
            if (!actionEntry(element)) continue;
            boolean group = element.getTagName().equals("group");
            String id = element.getAttribute("id");
            if (!id.isBlank() && (group || element.getTagName().equals("action")))
                entries.putIfAbsent(id, element);
            for (var placement : children(element)) {
                if (!placement.getTagName().equals("add-to-group")) continue;
                String groupId = placement.getAttribute("group-id");
                if (groupId.isBlank()) continue;
                var groupPlacements = placements.computeIfAbsent(groupId, ignored -> new ArrayList<>());
                if (groupPlacements.size() >= 512) throw new IllegalArgumentException("Too many placements in " + groupId);
                groupPlacements.add(new Placement(element, placement.getAttribute("anchor"),
                                                   placement.getAttribute("relative-to-action")));
            }
            if (group) index(element);
        }
    }

    private static String actionId(Element element) {
        return element.getTagName().equals("reference") ? element.getAttribute("ref") : element.getAttribute("id");
    }

    private List<Element> groupChildren(Element group) {
        var children = new ArrayList<>(children(group).stream().filter(DescriptorActions::actionEntry).toList());
        var relativePlacements = new ArrayList<Placement>();
        int first = 0;
        for (var placement : placements.getOrDefault(group.getAttribute("id"), List.of())) {
            if (children.contains(placement.action())) continue;
            switch (placement.anchor()) {
                case "first" -> children.add(first++, placement.action());
                case "before", "after" -> relativePlacements.add(placement);
                default -> children.add(placement.action());
            }
        }
        var previousAfter = new HashMap<String, Element>();
        while (!relativePlacements.isEmpty()) {
            boolean placed = false;
            for (var iterator = relativePlacements.iterator(); iterator.hasNext();) {
                var placement = iterator.next();
                if (children.contains(placement.action())) {
                    iterator.remove();
                    continue;
                }
                boolean after = placement.anchor().equals("after");
                var previous = after ? previousAfter.get(placement.relative()) : null;
                int index = previous == null ? 0 : children.indexOf(previous);
                if (previous == null) {
                    if (placement.relative().isBlank()) continue;
                    while (index < children.size() && !placement.relative().equals(actionId(children.get(index))))
                        index++;
                    if (index == children.size()) continue;
                }
                children.add(index + (after ? 1 : 0), placement.action());
                if (after) previousAfter.put(placement.relative(), placement.action());
                iterator.remove();
                placed = true;
            }
            if (!placed) {
                for (var unresolved : relativePlacements) {
                    if (!children.contains(unresolved.action())) children.add(unresolved.action());
                }
                break;
            }
        }
        return children;
    }

    void registerOwners(Map<String, PluginId> owners) {
        if (owner != null) for (String id : entries.keySet()) owners.putIfAbsent(id, owner);
    }

    void remove(String id) { entries.remove(id); }

    void collectActionIds(Set<String> ids) { ids.addAll(entries.keySet()); }

    Shortcut[] shortcuts(String id, String profile, ActionManager manager) {
        return shortcuts(id, profile, manager, new LinkedHashSet<>());
    }

    private Shortcut[] shortcuts(String id, String profile, ActionManager manager, Set<String> chain) {
        var element = entries.get(id);
        if (element == null) return manager.shortcutReference(id, profile);
        if (chain.size() >= 64 || !chain.add(id)) {
            throw new IllegalStateException("Recursive shortcut inheritance: " + id);
        }
        try {
            var inheritedId = element.getAttribute("use-shortcut-of");
            var bindings = new LinkedHashSet<Shortcut>();
            if (!inheritedId.isBlank()) {
                Collections.addAll(bindings, shortcuts(inheritedId, profile, manager, chain));
            }
            applyShortcuts(element, "$default", bindings);
            if (!"$default".equals(profile)) applyShortcuts(element, profile, bindings);
            return bindings.toArray(Shortcut[]::new);
        } finally {
            chain.remove(id);
        }
    }

    private static void applyShortcuts(Element action, String profile, Set<Shortcut> bindings) {
        for (var entry : children(action)) {
            if (!profile.equals(entry.getAttribute("keymap"))) continue;
            Shortcut shortcut;
            if ("keyboard-shortcut".equals(entry.getTagName())) {
                var first = com.intellij.openapi.keymap.KeymapUtil.getKeyStroke(entry.getAttribute("first-keystroke"));
                String tail = entry.getAttribute("second-keystroke");
                var second = tail.isBlank() ? null : com.intellij.openapi.keymap.KeymapUtil.getKeyStroke(tail);
                if (first == null || (!tail.isBlank() && second == null)) continue;
                shortcut = new KeyboardShortcut(first, second);
            } else if ("mouse-shortcut".equals(entry.getTagName())) {
                try { shortcut = com.intellij.openapi.keymap.KeymapUtil.parseMouseShortcut(entry.getAttribute("keystroke")); }
                catch (com.intellij.openapi.util.InvalidDataException ignored) { continue; }
            } else continue;
            if ("true".equals(entry.getAttribute("replace-all"))) bindings.clear();
            if ("true".equals(entry.getAttribute("remove"))) bindings.remove(shortcut);
            else bindings.add(shortcut);
        }
    }

    AnAction resolve(String id, ActionManager manager) {
        Element element = entries.get(id);
        if (element == null) return null;
        if (resolving.size() >= 64 || !resolving.add(id))
            throw new IllegalStateException("Recursive action reference: " + id);
        try { return create(element, manager); }
        finally { resolving.remove(id); }
    }

    ActionGroup platformGroup(String id, String label, ActionManager manager) {
        var contributions = placements.get(id);
        if (contributions == null || contributions.isEmpty()) return null;
        var document = contributions.get(0).action().getOwnerDocument();
        var group = document.createElement("group");
        group.setAttribute("id", id);
        group.setAttribute("text", label);
        group.setAttribute("popup", "true");
        return (ActionGroup) create(group, manager);
    }

    private final Map<String, Properties> messages = new HashMap<>();
    private int messageBudget = 4 * 1024 * 1024;

    private Properties readMessages(String bundle) {
        var values = new Properties();
        if (messageBudget <= 0 || !bundle.matches("[a-zA-Z0-9_$.]{1,256}")) return values;
        try (var stream = loader.getResourceAsStream(bundle.replace('.', '/') + ".properties")) {
            if (stream == null) return values;
            int limit = Math.min(messageBudget, 1048576);
            byte[] data = stream.readNBytes(limit + 1);
            messageBudget -= data.length;
            if (data.length <= limit)
                values.load(new java.io.StringReader(new String(data, java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.io.IOException | IllegalArgumentException ignored) {
            values.clear();
        }
        return values;
    }

    private String message(Element action, String field) {
        String id = action.getAttribute("id");
        if (id.isBlank()) return null;
        String bundle = "";
        for (var node = action.getParentNode(); node instanceof Element parent; node = parent.getParentNode()) {
            if (parent.hasAttribute("resource-bundle")) {
                bundle = parent.getAttribute("resource-bundle");
                break;
            }
        }
        if (bundle.isBlank()) {
            var root = action.getOwnerDocument().getDocumentElement();
            for (var node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element tag && "resource-bundle".equals(tag.getTagName())) {
                    bundle = tag.getTextContent().strip();
                    break;
                }
            }
        }
        if (bundle.isBlank()) return null;
        return messages.computeIfAbsent(bundle, this::readMessages)
            .getProperty(action.getTagName() + "." + id + "." + field);
    }

    private static Throwable unavailableCause(Throwable failure) {
        for (int depth = 0; depth < 16 && failure != null; depth++, failure = failure.getCause()) {
            if (failure instanceof ClassNotFoundException || failure instanceof LinkageError) return failure;
        }
        return null;
    }

    private AnAction unavailableAction(Element definition, Throwable failure) {
        String text = definition.hasAttribute("text") ? definition.getAttribute("text") : message(definition, "text");
        if (text == null || text.isBlank()) text = actionId(definition);
        if (text.isBlank()) text = definition.getAttribute("class");
        var action = new AnAction(text + " · Unavailable (" + failure + ")") {
            @Override
            public void actionPerformed(AnActionEvent event) {
                throw new IllegalStateException("Unavailable action", failure);
            }
        };
        action.getTemplatePresentation().setEnabled(false);
        return action;
    }

    private javax.swing.Icon actionIcon(String name) {
        var resource = com.intellij.openapi.util.IconLoader.findIcon(name, loader);
        if (resource != null) return resource;
        if (name.length() > 256 || !name.matches("[a-zA-Z_$][a-zA-Z0-9_$.]*")) return null;
        int split = name.lastIndexOf('.');
        if (split < 0) return null;
        String owner = name.substring(0, split);
        if (owner.startsWith("AllIcons.")) owner = "com.intellij.icons." + owner;
        String fieldName = name.substring(split + 1);
        while ((split = owner.lastIndexOf('.')) > 0) {
            Class<?> type;
            try {
                type = Class.forName(owner, false, loader);
            } catch (ClassNotFoundException missing) {
                owner = owner.substring(0, split) + '$' + owner.substring(split + 1);
                continue;
            } catch (LinkageError unavailable) {
                return null;
            }
            try {
                var field = type.getField(fieldName);
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())
                        && javax.swing.Icon.class.isAssignableFrom(field.getType()))
                    return (javax.swing.Icon) field.get(null);
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                return null;
            }
            break;
        }
        return null;
    }

    private AnAction create(Element e, ActionManager manager) {
        String name = e.getAttribute("class");
        AnAction action;
        if (name.isBlank() && e.getTagName().equals("group")) action = new DefaultActionGroup();
        else try {
            var constructor = Class.forName(name, true, loader).asSubclass(AnAction.class).getDeclaredConstructor();
            if (!constructor.trySetAccessible()) throw new IllegalAccessException(name);
            action = constructor.newInstance();
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot construct action " + name, error);
        }
        String shortcutId = e.getAttribute("id");
        boolean declaresShortcut = e.hasAttribute("use-shortcut-of") || children(e).stream()
                .anyMatch(child -> "keyboard-shortcut".equals(child.getTagName()));
        if (!shortcutId.isBlank() && declaresShortcut) {
            action.setDescriptorShortcutSet(() -> shortcuts(shortcutId, ActionManager.defaultShortcutProfile(), manager));
        }
        var template = action.getTemplatePresentation();
        if (e.hasAttribute("icon")) {
            var icon = actionIcon(e.getAttribute("icon"));
            if (icon != null) template.setIcon(icon);
        }
        String text = e.hasAttribute("text") ? e.getAttribute("text") : message(e, "text");
        String description = e.hasAttribute("description") ? e.getAttribute("description") : message(e, "description");
        if (text != null) template.setText(text);
        if (description != null) template.setDescription(description);
        if (action instanceof ActionGroup group && e.hasAttribute("popup"))
            group.setPopup(Boolean.parseBoolean(e.getAttribute("popup")));
        if (action instanceof ActionGroup && Boolean.parseBoolean(e.getAttribute("compact")))
            template.putClientProperty(com.intellij.openapi.actionSystem.ex.ActionUtil.HIDE_DISABLED_CHILDREN, true);
        if (action instanceof DefaultActionGroup group) {
            for (var child : groupChildren(e)) {
                if (child.getTagName().equals("separator")) {
                    group.addSeparator(child.hasAttribute("text") ? child.getAttribute("text") : null);
                } else {
                    String id = actionId(child);
                    try {
                        var target = id.isBlank() && !child.getTagName().equals("reference")
                            ? create(child, manager) : manager.getAction(id);
                        if (target != null) group.add(target);
                    } catch (RuntimeException | LinkageError failure) {
                        var cause = unavailableCause(failure);
                        if (cause == null) throw failure;
                        Element definition = entries.getOrDefault(id, child);
                        group.add(unavailableAction(definition, cause));
                    }
                }
            }
        }
        return action;
    }
}
