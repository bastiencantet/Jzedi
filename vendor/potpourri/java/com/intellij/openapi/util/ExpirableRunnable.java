package com.intellij.openapi.util;

import com.intellij.openapi.project.Project;
import java.util.Objects;

public interface ExpirableRunnable extends Runnable, Expirable {
    static ExpirableRunnable forProject(Project project, Runnable delegate) {
        Objects.requireNonNull(project);
        Objects.requireNonNull(delegate);
        return new ExpirableRunnable() {
            @Override public boolean isExpired() { return project.isDisposed(); }
            @Override public void run() { delegate.run(); }
        };
    }
}
