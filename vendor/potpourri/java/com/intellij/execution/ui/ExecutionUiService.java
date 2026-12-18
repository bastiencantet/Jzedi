package com.intellij.execution.ui;

import com.intellij.execution.ExecutionResult;
import com.intellij.execution.runners.ExecutionEnvironment;
import com.intellij.execution.runners.RunContentBuilder;
import com.intellij.openapi.application.ApplicationManager;

public class ExecutionUiService {
    public static ExecutionUiService getInstance() {
        return ApplicationManager.getApplication().getService(ExecutionUiService.class);
    }

    public RunContentDescriptor showRunContent(ExecutionResult result, ExecutionEnvironment environment) {
        if (result == null) return null;
        var builder = new RunContentBuilder(result, environment);
        return environment.isHeadless() ? builder.buildHiddenDescriptor(environment.getContentToReuse())
                : builder.showRunContent(environment.getContentToReuse());
    }
}
