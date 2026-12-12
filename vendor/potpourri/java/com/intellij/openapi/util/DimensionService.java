package com.intellij.openapi.util;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import java.awt.Dimension;
import java.awt.Point;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Geometry owned by the current worker. No native windows or file persistence are required. */
public final class DimensionService extends SimpleModificationTracker {
    private static final Key<Scope> PROJECT_GEOMETRY = Key.create("potpourri.dimensionService");
    private static final int MAX_ENTRIES = 128;
    private static final class Scope {
        final Map<String, Dimension> sizes = new LinkedHashMap<>();
        final Map<String, Point> positions = new LinkedHashMap<>();
    }
    private final Scope worker = new Scope();

    public static DimensionService getInstance() {
        return ApplicationManager.getApplication().getService(DimensionService.class);
    }

    private Scope scope(Project project) {
        if (project == null) return worker;
        var current = project.getUserData(PROJECT_GEOMETRY);
        return current != null ? current : project.putUserDataIfAbsent(PROJECT_GEOMETRY, new Scope());
    }

    private static String key(String key) {
        Objects.requireNonNull(key);
        if (key.isEmpty() || key.length() > 512 || key.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid dialog geometry key");
        }
        return key;
    }

    private <T> void set(Map<String, T> values, String name, T value) {
        String key = key(name);
        if (value == null) {
            if (values.remove(key) != null) incModificationCount();
            return;
        }
        if (!values.containsKey(key) && values.size() == MAX_ENTRIES) {
            var entries = values.keySet().iterator();
            entries.next();
            entries.remove();
        }
        if (!value.equals(values.put(key, value))) incModificationCount();
    }

    public Dimension getSize(String key) { return getSize(key, null); }
    public synchronized Dimension getSize(String key, Project project) {
        var size = scope(project).sizes.get(key(key));
        return size == null ? null : new Dimension(size);
    }
    public void setSize(String key, Dimension size) { setSize(key, size, null); }
    public synchronized void setSize(String key, Dimension size, Project project) {
        if (size != null && (size.width < 0 || size.height < 0)) throw new IllegalArgumentException("Negative dialog size");
        set(scope(project).sizes, key, size == null ? null : new Dimension(size));
    }
    public Point getLocation(String key) { return getLocation(key, null); }
    public synchronized Point getLocation(String key, Project project) {
        var point = scope(project).positions.get(key(key));
        return point == null ? null : new Point(point);
    }
    public void setLocation(String key, Point point) { setLocation(key, point, null); }
    public synchronized void setLocation(String key, Point point, Project project) {
        set(scope(project).positions, key, point == null ? null : new Point(point));
    }
}
