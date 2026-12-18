package com.intellij.codeInsight.template.impl;

import com.intellij.codeInsight.template.Template;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class TemplateSettings implements Disposable {
    public static final String USER_GROUP_NAME = "user";
    public static final String TEMPLATE = "template";
    public static final char SPACE_CHAR = ' ';
    public static final char TAB_CHAR = '\t';
    public static final char ENTER_CHAR = '\n';
    public static final char DEFAULT_CHAR = 'D';
    public static final char CUSTOM_CHAR = 'C';
    public static final char NONE_CHAR = 'N';

    private record TemplateKey(String key, String group) {}
    private final Map<TemplateKey, TemplateImpl> templates = new LinkedHashMap<>();
    private char defaultShortcut = TAB_CHAR;

    public static TemplateSettings getInstance() { return ApplicationManager.getApplication().getService(TemplateSettings.class); }
    public synchronized Collection<? extends TemplateImpl> getTemplatesAsList() { return List.copyOf(templates.values()); }
    public synchronized TemplateImpl[] getTemplates() { return templates.values().toArray(TemplateImpl[]::new); }
    public synchronized char getDefaultShortcutChar() { return defaultShortcut; }
    public synchronized void setDefaultShortcutChar(char value) { defaultShortcut = value; }
    public synchronized Collection<TemplateImpl> getTemplates(String key) {
        return templates.values().stream().filter(template -> template.getKey().equals(key)).toList();
    }
    public synchronized TemplateImpl getTemplate(String key, String group) { return templates.get(new TemplateKey(key, group)); }
    public synchronized Template getTemplateById(String id) {
        return templates.values().stream().filter(template -> Objects.equals(template.getId(), id)).findFirst().orElse(null);
    }
    public synchronized int getMaxKeyLength() {
        return templates.values().stream().mapToInt(template -> template.getKey().length()).max().orElse(0);
    }
    public synchronized void addTemplate(Template candidate) {
        if (!(candidate instanceof TemplateImpl template) || template.getKey().isEmpty())
            throw new IllegalArgumentException("A registered template must have a nonempty abbreviation");
        templates.put(new TemplateKey(template.getKey(), template.getGroupName()), template);
    }
    public synchronized void removeTemplate(Template candidate) {
        if (candidate instanceof TemplateImpl template)
            templates.remove(new TemplateKey(template.getKey(), template.getGroupName()), template);
    }
    public synchronized char getShortcutChar(TemplateImpl template) {
        return template.getShortcutChar() == DEFAULT_CHAR ? defaultShortcut : template.getShortcutChar();
    }
    public synchronized List<TemplateImpl> collectMatchingCandidates(String text, Character shortcut, boolean hasArgument) {
        var result = new ArrayList<TemplateImpl>();
        for (var template : templates.values()) {
            var key = template.getKey();
            int start = text.length() - key.length();
            if (!template.isDeactivated() && template.hasArgument() == hasArgument
                    && (shortcut == null || getShortcutChar(template) == shortcut)
                    && start >= 0 && text.endsWith(key)
                    && (start == 0 || !Character.isJavaIdentifierPart(text.codePointBefore(start)))) result.add(template);
        }
        result.sort(Comparator.comparingInt((TemplateImpl template) -> template.getKey().length()).reversed());
        return result;
    }

    @Override public synchronized void dispose() { templates.clear(); }
}
