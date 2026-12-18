package com.intellij.openapi.startup;

import com.intellij.openapi.project.Project;
import kotlin.Unit;
import kotlin.coroutines.Continuation;

@FunctionalInterface
public interface ProjectActivity {
    Object execute(Project project, Continuation<? super Unit> continuation);
}
