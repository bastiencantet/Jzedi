package com.intellij.openapi.progress.impl;

import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.TaskInfo;
import com.intellij.openapi.project.Project;

public class BackgroundableProcessIndicator extends EmptyProgressIndicator {
    private final Project project;
    private final TaskInfo task;

    public BackgroundableProcessIndicator(Project project, TaskInfo task) {
        this.project = project;
        this.task = task;
    }

    public TaskInfo getTaskInfo() { return task; }
    public Project getProject() { return project; }
}
