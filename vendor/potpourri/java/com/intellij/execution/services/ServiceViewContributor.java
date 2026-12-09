package com.intellij.execution.services;
import com.intellij.openapi.project.Project;
import java.util.List;

public interface ServiceViewContributor<T> {
    ServiceViewDescriptor getViewDescriptor(Project project);
    List<T> getServices(Project project);
    ServiceViewDescriptor getServiceDescriptor(Project project, T service);
}
