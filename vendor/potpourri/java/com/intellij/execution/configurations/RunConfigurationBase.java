package com.intellij.execution.configurations;

import com.intellij.execution.ui.FragmentedSettings;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.InvalidDataException;
import com.intellij.openapi.util.UserDataHolderBase;
import java.util.List;
import javax.swing.Icon;
import org.jdom.Element;

public abstract class RunConfigurationBase<T> extends UserDataHolderBase
        implements RunConfiguration, FragmentedSettings {
    private final Project project;
    private final ConfigurationFactory factory;
    private String name;
    private List<Option> selectedOptions = List.of();
    private boolean allowRunningInParallel;

    protected RunConfigurationBase(Project project, ConfigurationFactory factory, String name) {
        this.project = project;
        this.factory = factory;
        this.name = name;
    }

    @Override public final ConfigurationFactory getFactory() { return factory; }
    @Override public final Project getProject() { return project; }
    @Override public final String getName() { return name; }
    @Override public final void setName(String name) { this.name = name; }
    @Override public Icon getIcon() { return factory == null ? null : factory.getIcon(this); }
    @Override public List<Option> getSelectedOptions() { return selectedOptions; }
    @Override public void setSelectedOptions(List<Option> options) { selectedOptions = List.copyOf(options); }
    public final boolean isAllowRunningInParallel() { return allowRunningInParallel; }
    public final void setAllowRunningInParallel(boolean value) { allowRunningInParallel = value; }
    public void onNewConfigurationCreated() {}
    public void onConfigurationCopied() {}

    @Override public void readExternal(Element element) throws InvalidDataException {
        var options = new java.util.ArrayList<Option>();
        for (var child : element.getChildren("fragmentOption")) {
            var name = child.getAttributeValue("name");
            if (name != null) options.add(new Option(name, !"false".equals(child.getAttributeValue("visible"))));
        }
        setSelectedOptions(options);
    }

    @Override public void writeExternal(Element element) {
        for (var option : selectedOptions) {
            if (option.getName() != null) element.addContent(new Element("fragmentOption")
                .setAttribute("name", option.getName()).setAttribute("visible", Boolean.toString(option.getVisible())));
        }
    }

    @Override public RunConfiguration clone() {
        var copy = (RunConfigurationBase<?>) super.clone();
        copy.selectedOptions = selectedOptions.stream().map(option -> {
            var duplicate = new Option();
            duplicate.setName(option.getName());
            duplicate.setVisible(option.getVisible());
            return duplicate;
        }).toList();
        return copy;
    }
}
