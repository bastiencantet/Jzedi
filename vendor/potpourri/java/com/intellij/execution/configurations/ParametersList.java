package com.intellij.execution.configurations;

import com.intellij.util.execution.ParametersListUtil;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ParametersList implements Cloneable {
    private static final Pattern MACRO = Pattern.compile("\\$\\{([^{}]+)}");
    private final List<String> parameters = new ArrayList<>();
    private final List<ParamsGroup> groups = new ArrayList<>();
    private final Map<String, String> macros = new LinkedHashMap<>();

    public boolean hasParameter(String parameter) { return getList().contains(parameter); }
    public boolean hasProperty(String name) { return getProperties().containsKey(name); }
    public String getPropertyValue(String name) { return getProperties().get(name); }
    public Map<String, String> getProperties() { return getProperties("-D"); }
    public Map<String, String> getProperties(String prefix) {
        var properties = new LinkedHashMap<String, String>();
        for (String value : getList()) {
            if (!value.startsWith(prefix) || value.length() == prefix.length()) continue;
            var pair = value.substring(prefix.length());
            int equals = pair.indexOf('=');
            properties.put(equals < 0 ? pair : pair.substring(0, equals), equals < 0 ? null : pair.substring(equals + 1));
        }
        return properties;
    }
    public String getParametersString() { return join(getList()); }
    public String[] getArray() { return getList().toArray(String[]::new); }
    public List<String> getList() {
        var result = new ArrayList<>(parameters);
        for (var group : groups) result.addAll(group.getParameters());
        return result;
    }
    public void clearAll() { parameters.clear(); groups.clear(); }
    public void prepend(String value) { addAt(0, value); }
    public void prependAll(String... values) {
        for (int i = values.length - 1; i >= 0; i--) prepend(values[i]);
    }
    public void addParametersString(String text) { addAll(ParametersListUtil.parse(text)); }
    public void add(String value) { parameters.add(expandMacros(value)); }
    public void add(String name, String value) { add(name); add(value); }
    public void addAll(String... values) { addAll(List.of(values)); }
    public void addAll(List<String> values) { values.forEach(this::add); }
    public void addAt(int index, String value) { parameters.add(index, expandMacros(value)); }
    public void set(int index, String value) { parameters.set(index, expandMacros(value)); }
    public String get(int index) { return parameters.get(index); }
    public String getLast() { return parameters.isEmpty() ? null : parameters.get(parameters.size() - 1); }
    public int getParametersCount() { return parameters.size(); }
    public List<String> getParameters() { return Collections.unmodifiableList(parameters); }
    public List<ParamsGroup> getParamsGroups() { return Collections.unmodifiableList(groups); }
    public int getParamsGroupsCount() { return groups.size(); }
    public ParamsGroup addParamsGroup(String id) { return addParamsGroup(new ParamsGroup(id)); }
    public ParamsGroup addParamsGroup(ParamsGroup group) { return addParamsGroupAt(groups.size(), group); }
    public ParamsGroup addParamsGroupAt(int index, String id) { return addParamsGroupAt(index, new ParamsGroup(id)); }
    public ParamsGroup addParamsGroupAt(int index, ParamsGroup group) {
        Objects.requireNonNull(group);
        if (group.getParametersList() == this || group.getParametersList().containsGroup(this))
            throw new IllegalArgumentException("Parameter groups cannot form a cycle");
        groups.add(index, group);
        return group;
    }
    private boolean containsGroup(ParametersList list) {
        return groups.stream().anyMatch(group -> group.getParametersList() == list || group.getParametersList().containsGroup(list));
    }
    public ParamsGroup getParamsGroupAt(int index) { return groups.get(index); }
    public ParamsGroup getParamsGroup(String id) {
        return groups.stream().filter(group -> group.getId().equals(id)).findFirst().orElse(null);
    }
    public ParamsGroup removeParamsGroup(int index) { return groups.remove(index); }

    public void defineSystemProperty(String name) {
        var value = System.getProperty(name);
        if (value != null) defineProperty(name, value);
    }
    public void defineProperty(String name, String value) { if (!hasProperty(name)) addProperty(name, value); }
    public void addProperty(String name) { addProperty(name, null); }
    public void addProperty(String name, String value) { add("-D" + name + (value == null ? "" : "=" + value)); }
    public void addNotEmptyProperty(String name, String value) { if (value != null && !value.isEmpty()) addProperty(name, value); }

    public void replaceOrAppend(String prefix, String value) {
        if (!replace(prefix, value)) add(value);
    }
    public void replaceOrPrepend(String prefix, String value) {
        if (!replace(prefix, value)) prepend(value);
    }
    private boolean replace(String prefix, String value) {
        for (int i = 0; i < parameters.size(); i++) {
            if (!parameters.get(i).startsWith(prefix)) continue;
            if (value.isEmpty()) parameters.remove(i);
            else set(i, value);
            return true;
        }
        return value.isEmpty();
    }

    public String expandMacros(String value) {
        Objects.requireNonNull(value);
        if (macros.isEmpty() || value.indexOf('$') < 0) return value;
        return MACRO.matcher(value).replaceAll(match -> Matcher.quoteReplacement(macros.getOrDefault(match.group(1), match.group())));
    }
    public void patchMacroWithEnvs(Map<String, String> environment) { macros.putAll(environment); }

    @Override public ParametersList clone() { return copyTo(new ParametersList()); }
    public ParametersList copyTo(ParametersList target) {
        if (target == this) return target;
        target.parameters.addAll(parameters);
        target.macros.putAll(macros);
        for (var group : groups) target.groups.add(group.clone());
        return target;
    }
    public static String join(List<String> values) { return ParametersListUtil.join(values); }
    public static String join(String... values) { return ParametersListUtil.join(values); }
    public static String[] parse(String text) { return ParametersListUtil.parseToArray(text); }
    @Override public String toString() { return getParametersString(); }
}
