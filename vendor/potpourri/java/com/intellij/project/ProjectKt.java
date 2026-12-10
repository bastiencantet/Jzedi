package com.intellij.project;

import com.intellij.openapi.components.impl.stores.IProjectStore;
import com.intellij.openapi.project.Project;
import java.util.UUID;

public final class ProjectKt {
    private ProjectKt() {}

    private static final class SessionStore implements IProjectStore {
        private final String id = UUID.randomUUID().toString();
        public String getProjectWorkspaceId() { return id; }
    }

    public static IProjectStore getStateStore(Project project) {
        return project.getService(SessionStore.class);
    }
}
