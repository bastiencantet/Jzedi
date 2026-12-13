package com.intellij.execution.actions;

import com.intellij.execution.Location;
import com.intellij.execution.PsiLocation;
import com.intellij.execution.RunManager;
import com.intellij.execution.configurations.ConfigurationType;
import com.intellij.execution.configurations.RunConfiguration;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import java.util.Objects;

public class ConfigurationContext {
    private final Location<PsiElement> location;
    private final Project project;
    private final RunConfiguration original;
    private final DataContext dataContext;
    private final String place;

    public ConfigurationContext(PsiElement element) {
        this(new PsiLocation<>(element), DataContext.EMPTY_CONTEXT, null);
    }

    private ConfigurationContext(Location<PsiElement> location, DataContext dataContext, String place) {
        this.location = location;
        this.place = place;
        var declared = CommonDataKeys.PROJECT.getData(dataContext);
        this.project = location == null ? declared : location.getProject();
        if (declared != null && declared != project) {
            throw new IllegalArgumentException("The data context and PSI location belong to different projects");
        }
        var runtime = RunConfiguration.DATA_KEY.getData(dataContext);
        original = runtime != null && runtime.getProject() == project ? runtime : null;
        this.dataContext = dataContext == DataContext.EMPTY_CONTEXT ? getDefaultDataContext() : dataContext;
    }

    @SuppressWarnings("unchecked")
    public static ConfigurationContext createEmptyContextForLocation(Location<?> location) {
        return new ConfigurationContext((Location<PsiElement>) Objects.requireNonNull(location),
            DataContext.EMPTY_CONTEXT, null);
    }

    public static ConfigurationContext getFromContext(DataContext dataContext) {
        return getFromContext(dataContext, null);
    }

    public static ConfigurationContext getFromEvent(AnActionEvent event) {
        return getFromContext(event.getDataContext(), event.getPlace());
    }

    @SuppressWarnings("unchecked")
    public static ConfigurationContext getFromContext(DataContext dataContext, String place) {
        Objects.requireNonNull(dataContext);
        Location<PsiElement> location = (Location<PsiElement>) Location.DATA_KEY.getData(dataContext);
        if (location == null) {
            PsiElement element = CommonDataKeys.PSI_ELEMENT.getData(dataContext);
            if (element == null) element = CommonDataKeys.PSI_FILE.getData(dataContext);
            location = PsiLocation.fromPsiElement(element, PlatformCoreDataKeys.MODULE.getData(dataContext));
        }
        return new ConfigurationContext(location, dataContext, place);
    }

    public Location<PsiElement> getLocation() { return location; }
    public PsiElement getPsiLocation() { return location == null ? null : location.getPsiElement(); }
    public Project getProject() { return project; }
    public Module getModule() { return location == null ? null : location.getModule(); }
    public String getPlace() { return place; }
    public DataContext getDataContext() { return dataContext; }

    public DataContext getDefaultDataContext() {
        return key -> {
            if (CommonDataKeys.PROJECT.is(key)) return project;
            if (PlatformCoreDataKeys.MODULE.is(key)) return getModule();
            if (Location.DATA_KEY.is(key)) return location;
            if (CommonDataKeys.PSI_ELEMENT.is(key)) return getPsiLocation();
            return null;
        };
    }

    public RunManager getRunManager() { return RunManager.getInstance(Objects.requireNonNull(project)); }

    public RunConfiguration getOriginalConfiguration(ConfigurationType type) {
        return original == null || (type != null && original.getType() != type) ? null : original;
    }

    public boolean isCompatibleWithOriginalRunConfiguration(ConfigurationType type) {
        return original == null || original.getType() == Objects.requireNonNull(type);
    }
}
