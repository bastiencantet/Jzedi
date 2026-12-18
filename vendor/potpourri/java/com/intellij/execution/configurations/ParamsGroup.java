package com.intellij.execution.configurations;

import java.util.List;
import java.util.Objects;

public final class ParamsGroup implements Cloneable {
    private final String id;
    private final ParametersList parameters = new ParametersList();

    public ParamsGroup(String id) { this.id = Objects.requireNonNull(id); }
    public String getId() { return id; }
    public void addParameter(String value) { parameters.add(value); }
    public void addParameterAt(int index, String value) { parameters.addAt(index, value); }
    public void addParameters(String... values) { parameters.addAll(values); }
    public void addParameters(List<String> values) { parameters.addAll(values); }
    public void addParametersString(String value) { parameters.addParametersString(value); }
    public List<String> getParameters() { return parameters.getList(); }
    public ParametersList getParametersList() { return parameters; }
    @Override public ParamsGroup clone() {
        var result = new ParamsGroup(id);
        parameters.copyTo(result.parameters);
        return result;
    }
    @Override public String toString() { return id + ": " + parameters; }
}
