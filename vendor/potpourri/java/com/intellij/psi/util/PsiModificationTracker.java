package com.intellij.psi.util;

import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.psi.PsiManager;
import com.intellij.util.messages.Topic;
import java.util.function.Predicate;

@FunctionalInterface
public interface PsiModificationTracker extends ModificationTracker {
    Key<?> MODIFICATION_COUNT = Key.create("MODIFICATION_COUNT");
    Key<?> JAVA_STRUCTURE_MODIFICATION_COUNT = Key.create("JAVA_STRUCTURE_MODIFICATION_COUNT");
    interface Listener { void modificationCountChanged(); }
    Topic<Listener> TOPIC = Topic.create("PSI modification", Listener.class);
    static PsiModificationTracker getInstance(Project project) { return PsiManager.getInstance(project).getModificationTracker(); }
    default ModificationTracker getJavaStructureModificationTracker() { return this; }
    default ModificationTracker forLanguage(Language language) { return this; }
    default ModificationTracker forLanguages(Predicate<? super Language> filter) { return this; }
}
