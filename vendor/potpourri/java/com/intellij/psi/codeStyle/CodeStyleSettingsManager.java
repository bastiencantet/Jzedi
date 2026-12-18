package com.intellij.psi.codeStyle;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings.IndentOptions;
import java.util.Collection;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

public class CodeStyleSettingsManager {
    public volatile CodeStyleSettings PER_PROJECT_SETTINGS;
    public volatile boolean USE_PER_PROJECT_SETTINGS;
    public volatile String PREFERRED_PROJECT_CODE_STYLE;

    private final Project project;
    private final CodeStyleSettings defaults;
    private final ThreadLocal<CodeStyleSettings> local = new ThreadLocal<>();
    private volatile CodeStyleSettings temporary;

    public CodeStyleSettingsManager() { this(null); }

    protected CodeStyleSettingsManager(Project project) {
        this.project = project;
        defaults = project == null ? CodeStyleSettings.getDefaults() : project.getService(CodeStyleSettings.class);
    }

    public static CodeStyleSettingsManager getInstance(Project project) {
        return project == null ? getInstance() : project.getService(CodeStyleSettingsManager.class);
    }

    public static CodeStyleSettingsManager getInstance() {
        return ApplicationManager.getApplication().getService(CodeStyleSettingsManager.class);
    }

    public static CodeStyleSettings getSettings(Project project) { return getInstance(project).getCurrentSettings(); }

    public CodeStyleSettings getCurrentSettings() {
        var override = local.get();
        if (override != null) return override;
        override = temporary;
        if (override != null) return override;
        var projectSettings = PER_PROJECT_SETTINGS;
        return USE_PER_PROJECT_SETTINGS && projectSettings != null ? projectSettings : defaults;
    }

    public CodeStyleSettings createSettings() { return createSettings(true); }
    public CodeStyleSettings createSettings(boolean loadExtensions) { return new CodeStyleSettings(loadExtensions, false); }
    public final CodeStyleSettings createTemporarySettings() { return cloneSettings(getCurrentSettings()); }
    public final CodeStyleSettings cloneSettings(CodeStyleSettings source) { return source.clone(); }
    public static CodeStyleSettings createTestSettings(CodeStyleSettings source) { return source.clone(); }
    protected Project getProject() { return project; }
    public CodeStyleSettings getMainProjectCodeStyle() { return PER_PROJECT_SETTINGS; }
    public void setMainProjectCodeStyle(CodeStyleSettings settings) {
        PER_PROJECT_SETTINGS = settings;
    }

    public void setTemporarySettings(CodeStyleSettings settings) { temporary = Objects.requireNonNull(settings); }
    public void dropTemporarySettings() { temporary = null; }
    public CodeStyleSettings getTemporarySettings() { return temporary; }
    public CodeStyleSettings getLocalSettings() { return local.get(); }

    public void runWithLocalSettings(CodeStyleSettings settings, Runnable operation) {
        computeWithLocalSettings(settings, ignored -> { operation.run(); return null; });
    }

    public void runWithLocalSettings(CodeStyleSettings settings, Consumer<? super CodeStyleSettings> operation) {
        computeWithLocalSettings(settings, current -> { operation.accept(current); return null; });
    }

    public <T> T computeWithLocalSettings(CodeStyleSettings settings, Function<? super CodeStyleSettings, T> operation) {
        var previous = local.get();
        local.set(Objects.requireNonNull(settings));
        try { return operation.apply(settings); }
        finally {
            if (previous == null) local.remove();
            else local.set(previous);
        }
    }

    public void doWithTemporarySettings(CodeStyleSettings settings, Runnable operation) {
        var previous = temporary;
        setTemporarySettings(settings);
        try { operation.run(); }
        finally { temporary = previous; }
    }

    public void doWithTemporarySettings(CodeStyleSettings settings, Consumer<? super CodeStyleSettings> operation) {
        var previous = temporary;
        try { operation.accept(cloneSettings(settings)); }
        finally { temporary = previous; }
    }

    public final void registerFileTypeIndentOptions(Collection<? extends CodeStyleSettings> settings,
                                                    FileType type, IndentOptions options) {
        settings.forEach(style -> style.registerFileTypeIndentOptions(type, options));
    }

    public final void unregisterFileTypeIndentOptions(Collection<? extends CodeStyleSettings> settings, FileType type) {
        settings.forEach(style -> style.unregisterFileTypeIndentOptions(type));
    }
}
