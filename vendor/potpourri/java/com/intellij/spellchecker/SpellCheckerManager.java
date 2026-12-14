package com.intellij.spellchecker;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.openapi.util.registry.RegistryManager;
import com.intellij.spellchecker.dictionary.Dictionary;
import com.intellij.spellchecker.dictionary.DictionaryChecker;
import com.intellij.spellchecker.dictionary.EditableDictionary;
import com.intellij.spellchecker.dictionary.ProjectDictionary;
import com.intellij.spellchecker.dictionary.RuntimeDictionaryProvider;
import com.intellij.spellchecker.dictionary.UserDictionary;
import com.intellij.spellchecker.engine.DictionaryModificationTracker;
import com.intellij.spellchecker.engine.SpellCheckerEngine;
import com.intellij.spellchecker.state.AppDictionaryState;
import com.intellij.spellchecker.state.DictionaryStateListener;
import com.intellij.spellchecker.state.ProjectDictionaryState;
import com.intellij.util.EventDispatcher;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import kotlinx.coroutines.CoroutineScope;
import potpourri.WindowPool;

public final class SpellCheckerManager implements Disposable {
    public static final Companion Companion = new Companion();
    private static final ExtensionPointName<BundledDictionaryProvider> BUNDLED_PROVIDERS =
            new ExtensionPointName<>("com.intellij.spellchecker.bundledDictionaryProvider");

    private final Project project;
    private final ClassLoader owner;
    private final Application application;
    private final SpellCheckerEngine engine;
    private volatile boolean disposed;
    private final ProjectDictionary projectDictionary;
    private final EditableDictionary appDictionary;
    private final EventDispatcher<DictionaryStateListener> listeners = EventDispatcher.create(DictionaryStateListener.class);

    public SpellCheckerManager(Project project) {
        this.project = Objects.requireNonNull(project);
        owner = WindowPool.pluginCallerLoader();
        application = ApplicationManager.getApplication();
        requireLiveOwner();
        engine = requireService(project, SpellCheckerEngine.class);
        projectDictionary = requireService(project, ProjectDictionaryState.class).getProjectDictionary();
        appDictionary = AppDictionaryState.getInstance().getDictionary();
        engine.addModifiableDictionary(projectDictionary);
        engine.addModifiableDictionary(appDictionary);
    }

    public SpellCheckerManager(Project project, CoroutineScope scope) {
        this(project);
        Objects.requireNonNull(scope);
    }

    private static <T> T requireService(Project project, Class<T> type) {
        T service = project.getService(type);
        if (service == null) throw new IllegalStateException("Missing project service " + type.getName());
        return service;
    }

    public static SpellCheckerManager getInstance(Project project) {
        return requireService(project, SpellCheckerManager.class);
    }

    public Project getProject() { return project; }
    public SpellCheckerEngine getSpellChecker() {
        requireLiveOwner();
        return engine;
    }

    private void requireLiveOwner() {
        var window = WindowPool.windowOwnerOf(owner);
        if (disposed || project.isDisposed() || application.isDisposed()
                || WindowPool.pluginCallerLoader() != owner
                || (window != null && WindowPool.windowProjectOf(window) != project))
            throw new ProcessCanceledException();
    }

    public ProjectDictionary getProjectDictionary$intellij_spellchecker() {
        requireLiveOwner();
        return projectDictionary;
    }

    public EditableDictionary getAppDictionary$intellij_spellchecker() {
        requireLiveOwner();
        return appDictionary;
    }

    public Set<String> getUserDictionaryWords() {
        requireLiveOwner();
        return combined(projectDictionary.getEditableWords(), appDictionary.getEditableWords());
    }

    public Set<String> getUserCamelCaseWords() {
        requireLiveOwner();
        return combined(projectDictionary.getCamelCaseWords(), appDictionary.getCamelCaseWords());
    }

    private static Set<String> combined(Set<String> projectWords, Set<String> appWords) {
        var words = new LinkedHashSet<>(projectWords);
        words.addAll(appWords);
        return Set.copyOf(words);
    }

    public void addUserDictionaryChangedListener(DictionaryStateListener listener, Disposable parent) {
        requireLiveOwner();
        listeners.addListener(listener, parent);
    }

    public void updateUserDictionary(Collection<String> words) {
        requireLiveOwner();
        var requested = Set.copyOf(words);
        if (requested.size() > 8192 || requested.stream().anyMatch(word ->
                word.isBlank() || word.length() > 256 || word.chars().anyMatch(Character::isISOControl))) {
            throw new IllegalArgumentException("Invalid user dictionary words");
        }
        boolean projectChanged;
        boolean appChanged;
        synchronized (appDictionary) {
            requireLiveOwner();
            var appWords = appDictionary.getEditableWords();
            var projectWords = projectDictionary.getEditableWords();
            var nextProject = new LinkedHashSet<>(projectWords);
            nextProject.retainAll(requested);
            for (String word : requested) {
                if (!appWords.contains(word)) nextProject.add(word);
            }
            var nextApp = new LinkedHashSet<>(appWords);
            nextApp.retainAll(requested);
            projectChanged = !projectWords.equals(nextProject);
            appChanged = !appWords.equals(nextApp);
            if (!projectChanged && !appChanged) return;
            if (projectChanged) projectDictionary.replaceAll(nextProject);
            if (appChanged) appDictionary.replaceAll(nextApp);
        }
        DictionaryModificationTracker.getInstance(project).incModificationCount();
        if (projectChanged) listeners.getMulticaster().dictChanged(projectDictionary);
        if (appChanged) listeners.getMulticaster().dictChanged(appDictionary);
    }

    public void loadDictionary(String path) {
        requireLiveOwner();
        Objects.requireNonNull(path, "path");
        if (!com.intellij.spellchecker.settings.SpellCheckerSettings.getInstance(project)
                .getCustomDictionariesPaths().contains(path))
            throw new SecurityException("The selected dictionary is not part of the committed settings");
        var words = potpourri.SettingsDictionaryFiles.consume(project, path);
        requireLiveOwner();
        // Install the verified snapshot synchronously. An asynchronous FileLoader would reopen
        // a path after the transaction and could install data after removal or retirement.
        engine.addDictionary(new UserDictionary(path, words));
    }

    public void removeDictionaries(List<String> paths) {
        requireLiveOwner();
        for (String path : new LinkedHashSet<>(List.copyOf(paths))) {
            requireLiveOwner();
            engine.removeDictionary(path);
        }
    }

    public boolean hasProblem(String word) {
        requireLiveOwner();
        if (engine.isCorrect(Objects.requireNonNull(word))) return false;
        return DictionaryChecker.EP_NAME.getExtensionList().stream().noneMatch(checker -> checker.isCorrect(project, word));
    }

    public List<String> getSuggestions(String text) {
        requireLiveOwner();
        int limit = RegistryManager.getInstance().intValue("spellchecker.corrections.limit", 5);
        return engine.getSuggestions(Objects.requireNonNull(text), limit, 1).stream().distinct().toList();
    }

    public static List<String> getBundledDictionaries() {
        return BUNDLED_PROVIDERS.getExtensionList().stream()
                .flatMap(provider -> Arrays.stream(provider.getBundledDictionaries())).toList();
    }

    public static List<Dictionary> getRuntimeDictionaries() {
        return RuntimeDictionaryProvider.EP_NAME.getExtensionList().stream()
                .flatMap(provider -> Arrays.stream(provider.getDictionaries())).toList();
    }

    // The project service container owns the engine and its lifetime.
    @Override public void dispose() { disposed = true; }

    public static final class Companion {
        private Companion() {}
        public SpellCheckerManager getInstance(Project project) { return SpellCheckerManager.getInstance(project); }
        public List<String> getBundledDictionaries() { return SpellCheckerManager.getBundledDictionaries(); }
        public List<Dictionary> getRuntimeDictionaries() { return SpellCheckerManager.getRuntimeDictionaries(); }

        public void restartInspections(Object reason) {
            Objects.requireNonNull(reason, "reason");
            var app = ApplicationManager.getApplication();
            var projects = app.getServiceIfCreated(ProjectManager.class);
            if (projects != null) projects.invokeLaterForOpenProjects(app,
                    project -> DaemonCodeAnalyzer.getInstance(project).restart());
        }
    }
}
