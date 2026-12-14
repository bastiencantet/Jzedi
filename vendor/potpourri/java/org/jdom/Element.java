package org.jdom;

import java.util.*;

/** Attribute and child nodes used by the in-memory settings serializer. */
public class Element {
    private String name;
    private final Map<String, String> attributes = new LinkedHashMap<>();
    private final List<Element> children = new ArrayList<>();
    private Element parent;

    public Element(String name) {
        this.name = validName(name);
    }
    private static String validName(String name) {
        if (name == null || !name.matches("[a-zA-Z_][a-zA-Z0-9_.-]*"))
            throw new IllegalArgumentException("Invalid element name");
        return name;
    }
    public String getName() { return name; }
    public Element setName(String name) {
        this.name = validName(name);
        return this;
    }
    public Element setAttribute(String key, String value) {
        if (!key.matches("[a-zA-Z_][a-zA-Z0-9_.-]*")) throw new IllegalArgumentException("Invalid attribute name");
        attributes.put(key, Objects.requireNonNull(value));
        return this;
    }
    public String getAttributeValue(String key) { return attributes.get(key); }
    public String getAttributeValue(String key, String fallback) { return attributes.getOrDefault(key, fallback); }
    public Map<String, String> attributeValues() { return Collections.unmodifiableMap(attributes); }
    public Element addContent(Element child) {
        if (child.parent != null) throw new IllegalArgumentException("Element already has a parent");
        for (Element ancestor = this; ancestor != null; ancestor = ancestor.parent)
            if (ancestor == child) throw new IllegalArgumentException("Cyclic XML tree");
        child.parent = this;
        children.add(child);
        return this;
    }
    public List<Element> getChildren() { return Collections.unmodifiableList(children); }
    public List<Element> getChildren(String name) {
        return children.stream().filter(child -> child.name.equals(name)).toList();
    }
    @Override public Element clone() {
        var copy = new Element(name);
        copy.attributes.putAll(attributes);
        for (var child : children) copy.addContent(child.clone());
        return copy;
    }

    public Element getChild(String name) {
        for (var child : children) if (child.name.equals(name)) return child;
        return null;
    }
}
