package com.intellij.spellchecker.engine;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.SimpleModificationTracker;

public final class DictionaryModificationTracker extends SimpleModificationTracker {
    public static final Companion Companion = new Companion();

    public static DictionaryModificationTracker getInstance(Project project) {
        return project.getService(DictionaryModificationTracker.class);
    }

    public static final class Companion {
        public DictionaryModificationTracker getInstance(Project project) {
            return DictionaryModificationTracker.getInstance(project);
        }
    }
}
