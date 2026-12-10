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
    private final Map<String, Element> entries = new LinkedHashMap<>();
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
        } catch (Exception error) {
            throw new IllegalArgumentException("Cannot read window actions", error);
        }
    }

    private static boolean requiresFrontend(Element root) {
        for (var node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (!(node instanceof Element deps) || !"dependencies".equals(deps.getTagName())) continue;
            for (var child = deps.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof Element module && "module".equals(module.getTagName())
                        && "intellij.platform.frontend".equals(module.getAttribute("name"))
                        && !"true".equals(module.getAttribute("optional"))) return true;
            }
        }
        return false;
    }

    private void index(Element parent) {
        for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (!(node instanceof Element e)) continue;
            boolean group = e.getTagName().equals("group");
            if (!group && !e.getTagName().equals("action")) continue;
            String id = e.getAttribute("id");
            if (!id.isBlank()) entries.putIfAbsent(id, e);
            if (group) index(e);
        }
    }

    void registerOwners(Map<String, PluginId> owners) {
        if (owner != null) for (String id : entries.keySet()) owners.putIfAbsent(id, owner);
    }

    void remove(String id) { entries.remove(id); }

    AnAction resolve(String id, ActionManager manager) {
        Element element = entries.get(id);
        if (element == null) return null;
        if (resolving.size() >= 64 || !resolving.add(id))
            throw new IllegalStateException("Recursive action reference: " + id);
        try { return create(element, manager); }
        finally { resolving.remove(id); }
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
        var template = action.getTemplatePresentation();
        if (e.hasAttribute("icon")) {
            var icon = com.intellij.openapi.util.IconLoader.findIcon(e.getAttribute("icon"), loader);
            if (icon != null) template.setIcon(icon);
        }
        String text = e.hasAttribute("text") ? e.getAttribute("text") : message(e, "text");
        String description = e.hasAttribute("description") ? e.getAttribute("description") : message(e, "description");
        if (text != null) template.setText(text);
        if (description != null) template.setDescription(description);
        if (action instanceof ActionGroup group && e.hasAttribute("popup"))
            group.setPopup(Boolean.parseBoolean(e.getAttribute("popup")));
        if (action instanceof DefaultActionGroup group) {
            for (var node = e.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (!(node instanceof Element child)) continue;
                switch (child.getTagName()) {
                    case "separator" -> group.addSeparator(child.hasAttribute("text") ? child.getAttribute("text") : null);
                    case "reference" -> {
                        var target = manager.getAction(child.getAttribute("ref"));
                        if (target != null) group.add(target);
                    }
                    case "action", "group" -> {
                        String id = child.getAttribute("id");
                        var target = id.isBlank() ? create(child, manager) : manager.getAction(id);
                        if (target != null) group.add(target);
                    }
                }
            }
        }
        return action;
    }
}
