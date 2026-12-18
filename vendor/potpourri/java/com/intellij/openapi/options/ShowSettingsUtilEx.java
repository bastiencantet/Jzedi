package com.intellij.openapi.options;

import com.intellij.openapi.project.Project;
import java.util.List;
import kotlin.Unit;
import kotlin.coroutines.Continuation;

public interface ShowSettingsUtilEx {
    Object showSettingsDialog(Project project, List<? extends ConfigurableGroup> groups, Continuation<? super Unit> continuation);
}
