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
            for (var node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (!(node instanceof Element element)) continue;
                switch (element.getTagName()) {
                    case "id" -> owner = PluginId.getId(element.getTextContent().strip());
                    case "name" -> { if (owner == null) owner = PluginId.getId(element.getTextContent().strip()); }
                    case "actions" -> index(element);
                }
            }
        } catch (Exception error) {
            throw new IllegalArgumentException("Cannot read window actions", error);
        }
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
        if (e.hasAttribute("text")) template.setText(e.getAttribute("text"));
        if (e.hasAttribute("description")) template.setDescription(e.getAttribute("description"));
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
