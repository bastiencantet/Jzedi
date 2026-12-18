package com.intellij.psi.codeStyle;

import com.intellij.lang.Language;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.LanguageFileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.InvalidDataException;
import com.intellij.openapi.util.SimpleModificationTracker;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.WriteExternalException;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings.IndentOptions;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings.WrapOnTyping;
import com.intellij.util.Processor;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jdom.Element;

public class CodeStyleSettings implements Cloneable {
    public static final int CURR_VERSION = 173;
    public static final String VERSION_ATTR = "version";
    public boolean AUTODETECT_INDENTS = true;
    public final IndentOptions OTHER_INDENT_OPTIONS = new IndentOptions();
    public String LINE_SEPARATOR;
    public int RIGHT_MARGIN = 120;
    public boolean WRAP_WHEN_TYPING_REACHES_RIGHT_MARGIN;
    public String FIELD_NAME_PREFIX = "";
    public String STATIC_FIELD_NAME_PREFIX = "";
    public String PARAMETER_NAME_PREFIX = "";
    public String LOCAL_VARIABLE_NAME_PREFIX = "";
    public String FIELD_NAME_SUFFIX = "";
    public String STATIC_FIELD_NAME_SUFFIX = "";
    public String PARAMETER_NAME_SUFFIX = "";
    public String LOCAL_VARIABLE_NAME_SUFFIX = "";
    public boolean GENERATE_FINAL_LOCALS;
    public boolean GENERATE_FINAL_PARAMETERS;
    public boolean USE_FQ_CLASS_NAMES;
    public boolean USE_SINGLE_CLASS_IMPORTS = true;
    public boolean INSERT_INNER_CLASS_IMPORTS;
    public boolean LAYOUT_STATIC_IMPORTS_SEPARATELY = true;
    public int CLASS_COUNT_TO_USE_IMPORT_ON_DEMAND = 5;
    public int NAMES_COUNT_TO_USE_IMPORT_ON_DEMAND = 3;
    public boolean ENABLE_JAVADOC_FORMATTING = true;
    public boolean JD_LEADING_ASTERISKS_ARE_ENABLED = true;
    public boolean FORMATTER_TAGS_ENABLED = true;
    public String FORMATTER_ON_TAG = "@formatter:on";
    public String FORMATTER_OFF_TAG = "@formatter:off";
    public volatile boolean FORMATTER_TAGS_ACCEPT_REGEXP;

    private final Map<String, CommonCodeStyleSettings> common = new LinkedHashMap<>();
    private final Map<FileType, IndentOptions> additionalIndents = new LinkedHashMap<>();
    private final Map<Class<?>, CustomCodeStyleSettings> custom = new LinkedHashMap<>();
    private final Map<CustomCodeStyleSettingsFactory, Class<?>> customFactories = new LinkedHashMap<>();
    private final Set<String> initializingLanguages = new HashSet<>();
    private final CommonCodeStyleSettings fallback = new CommonCodeStyleSettings(Language.ANY);
    private final SimpleModificationTracker tracker = new SimpleModificationTracker();
    private final boolean loadExtensions;
    private CodeStyleSettings parent;
    private List<Integer> softMargins = List.of();
    private List<String> repeatAnnotations = List.of();
    private int version = CURR_VERSION;

    public CodeStyleSettings() { this(true, true); }

    protected CodeStyleSettings(boolean loadExtensions, boolean register) {
        this.loadExtensions = loadExtensions;
        fallback.setRootSettings(this);
    }

    public static CodeStyleSettings getDefaults() { return ApplicationManager.getApplication().getService(CodeStyleSettings.class); }
    public CodeStyleSettings getParentSettings() { return parent; }
    public void setParentSettings(CodeStyleSettings settings) { parent = settings; }
    public SimpleModificationTracker getModificationTracker() { return tracker; }
    public int getVersion() { return version; }
    public String getLineSeparator() { return LINE_SEPARATOR == null ? System.lineSeparator() : LINE_SEPARATOR; }

    private synchronized CommonCodeStyleSettings findCommon(Language language) {
        for (var candidate = language; candidate != null && candidate != Language.ANY; candidate = candidate.getBaseLanguage()) {
            var id = candidate.getID();
            var settings = common.get(id);
            if (settings != null) return settings;
            if (!loadExtensions || initializingLanguages.contains(id)) continue;
            var provider = LanguageCodeStyleSettingsProvider.forLanguage(candidate);
            if (provider != null) {
                registerCommonSettings(provider);
                settings = common.get(id);
                if (settings != null) return settings;
            }
        }
        return null;
    }

    public CommonCodeStyleSettings getCommonSettings(Language language) {
        var settings = findCommon(language);
        return settings == null ? fallback : settings;
    }

    public synchronized CommonCodeStyleSettings getCommonSettings(String id) {
        var current = common.get(id);
        if (current != null) return current;
        if (id == null || !loadExtensions) return null;
        var provider = LanguageCodeStyleSettingsProvider.EP_NAME.findFirstSafe(candidate -> id.equals(candidate.getLanguage().getID()));
        if (provider != null) registerCommonSettings(provider);
        return common.get(id);
    }

    public synchronized void registerCommonSettings(LanguageCodeStyleProvider provider) {
        var language = provider.getLanguage();
        var id = language.getID();
        if (common.containsKey(id) || !initializingLanguages.add(id)) return;
        try {
            if (!provider.useBaseLanguageCommonSettings()) {
                var settings = provider.getDefaultCommonSettings();
                if (settings != null) common.put(id, settings.clone(this));
            }
        } finally { initializingLanguages.remove(id); }
    }

    public synchronized void removeCommonSettings(LanguageCodeStyleProvider provider) {
        common.remove(provider.getLanguage().getID());
    }

    public IndentOptions getIndentOptions() { return OTHER_INDENT_OPTIONS; }

    public synchronized IndentOptions getIndentOptions(FileType fileType) {
        if (fileType instanceof LanguageFileType languageType) {
            var commonSettings = findCommon(languageType.getLanguage());
            if (commonSettings != null && commonSettings.getIndentOptions() != null) return commonSettings.getIndentOptions();
        }
        return additionalIndents.getOrDefault(fileType, OTHER_INDENT_OPTIONS);
    }

    public synchronized IndentOptions getLanguageIndentOptions(Language language) {
        var settings = findCommon(Objects.requireNonNull(language));
        return settings == null || settings.getIndentOptions() == null ? OTHER_INDENT_OPTIONS : settings.getIndentOptions();
    }

    synchronized void registerFileTypeIndentOptions(FileType type, IndentOptions options) {
        additionalIndents.putIfAbsent(Objects.requireNonNull(type), options.copy());
    }

    synchronized void unregisterFileTypeIndentOptions(FileType type) { additionalIndents.remove(type); }

    public IndentOptions getIndentOptionsByDocument(Project project, Document document) {
        Objects.requireNonNull(document);
        var attached = IndentOptions.retrieveFromAssociatedDocument(document);
        if (attached != null) return attached;
        var psi = project == null || project.isDisposed() ? null : PsiDocumentManager.getInstance(project).getPsiFile(document);
        if (psi != null) return getIndentOptionsByFile(psi);
        var file = FileDocumentManager.getInstance().getFile(document);
        return getIndentOptions(file == null ? null : file.getFileType());
    }

    public IndentOptions getIndentOptionsByFile(PsiFile file) {
        if (file == null) return getIndentOptions();
        var virtualFile = file.getVirtualFile();
        var project = file.getProject();
        return virtualFile != null && project != null && !project.isDisposed()
                ? getIndentOptionsByFile(project, virtualFile, null) : getIndentOptions(file.getFileType());
    }

    public IndentOptions getIndentOptionsByFile(Project project, VirtualFile file, TextRange range) {
        return getIndentOptionsByFile(project, file, range, false, null);
    }

    public IndentOptions getIndentOptionsByFile(Project project, VirtualFile file, TextRange range, boolean ignoreDocument,
                                                Processor<? super FileIndentOptionsProvider> processor) {
        if (file == null) return getIndentOptions();
        var document = FileDocumentManager.getInstance().getCachedDocument(file);
        boolean wholeFile = document == null || new TextRange(0, document.getTextLength()).equals(range);
        if (!ignoreDocument && !wholeFile) {
            var attached = IndentOptions.retrieveFromAssociatedDocument(document);
            if (attached != null) {
                if (processor != null && attached.getFileIndentOptionsProvider() != null)
                    processor.process(attached.getFileIndentOptionsProvider());
                return attached;
            }
        }
        if (loadExtensions && project != null && !project.isDisposed()) {
            for (var provider : FileIndentOptionsProvider.EP_NAME.getExtensionList()) {
                if (!provider.isAllowed(wholeFile)) continue;
                var options = provider.getIndentOptions(project, this, file);
                if (options != null) {
                    var copy = options.copy();
                    copy.setFileIndentOptionsProvider(provider);
                    if (processor != null) processor.process(provider);
                    return copy;
                }
            }
        }
        return getIndentOptions(file.getFileType());
    }

    public int getTabSize(FileType fileType) { return getIndentOptions(fileType).TAB_SIZE; }
    public int getIndentSize(FileType fileType) { return getIndentOptions(fileType).INDENT_SIZE; }
    public int getContinuationIndentSize(FileType fileType) { return getIndentOptions(fileType).CONTINUATION_INDENT_SIZE; }
    public boolean useTabCharacter(FileType fileType) { return getIndentOptions(fileType).USE_TAB_CHARACTER; }
    public boolean isSmartTabs(FileType fileType) { return getIndentOptions(fileType).SMART_TABS; }

    public int getDefaultRightMargin() { return RIGHT_MARGIN; }
    public void setDefaultRightMargin(int margin) { RIGHT_MARGIN = margin; }

    public int getRightMargin(Language language) {
        var settings = findCommon(language);
        return settings == null || settings.RIGHT_MARGIN < 0 ? RIGHT_MARGIN : settings.RIGHT_MARGIN;
    }

    public void setRightMargin(Language language, int value) {
        var settings = findCommon(language);
        if (settings == null) setDefaultRightMargin(value);
        else settings.RIGHT_MARGIN = value;
    }

    public boolean isWrapOnTyping(Language language) {
        var settings = findCommon(language);
        int wrapOnTyping = settings == null ? WrapOnTyping.DEFAULT.intValue : settings.WRAP_ON_TYPING;
        return wrapOnTyping == WrapOnTyping.DEFAULT.intValue ? WRAP_WHEN_TYPING_REACHES_RIGHT_MARGIN
                : wrapOnTyping == WrapOnTyping.WRAP.intValue;
    }

    public List<Integer> getDefaultSoftMargins() { return softMargins; }
    public void setDefaultSoftMargins(List<Integer> margins) { softMargins = List.copyOf(margins); }
    public List<Integer> getSoftMargins(Language language) {
        var settings = findCommon(language);
        return settings == null || settings.getSoftMargins().isEmpty() ? softMargins : settings.getSoftMargins();
    }

    public void setSoftMargins(Language language, List<Integer> margins) {
        var settings = findCommon(language);
        if (settings == null) setDefaultSoftMargins(margins);
        else settings.setSoftMargins(margins);
    }

    public List<String> getRepeatAnnotations() { return repeatAnnotations; }
    public void setRepeatAnnotations(List<String> value) { repeatAnnotations = List.copyOf(value); }
    public boolean isLayoutStaticImportsSeparately() { return LAYOUT_STATIC_IMPORTS_SEPARATELY; }
    public void setLayoutStaticImportsSeparately(boolean value) { LAYOUT_STATIC_IMPORTS_SEPARATELY = value; }
    public int getNamesCountToUseImportOnDemand() { return NAMES_COUNT_TO_USE_IMPORT_ON_DEMAND; }
    public void setNamesCountToUseImportOnDemand(int value) { NAMES_COUNT_TO_USE_IMPORT_ON_DEMAND = value; }
    public int getClassCountToUseImportOnDemand() { return CLASS_COUNT_TO_USE_IMPORT_ON_DEMAND; }
    public void setClassCountToUseImportOnDemand(int value) { CLASS_COUNT_TO_USE_IMPORT_ON_DEMAND = value; }
    public boolean isInsertInnerClassImports() { return INSERT_INNER_CLASS_IMPORTS; }
    public void setInsertInnerClassImports(boolean value) { INSERT_INNER_CLASS_IMPORTS = value; }
    public boolean isUseSingleClassImports() { return USE_SINGLE_CLASS_IMPORTS; }
    public void setUseSingleClassImports(boolean value) { USE_SINGLE_CLASS_IMPORTS = value; }
    public boolean isUseFqClassNames() { return USE_FQ_CLASS_NAMES; }
    public void setUseFqClassNames(boolean value) { USE_FQ_CLASS_NAMES = value; }

    public synchronized <T extends CustomCodeStyleSettings> T getCustomSettings(Class<T> type) {
        if (loadExtensions && !custom.containsKey(type)) loadCustomSettings();
        var value = getCustomSettingsIfCreated(type);
        if (value == null) throw new IllegalStateException("No code style settings provider for " + type.getName());
        return value;
    }

    public synchronized <T extends CustomCodeStyleSettings> T getCustomSettingsIfCreated(Class<T> type) {
        return type.cast(custom.get(type));
    }

    private void loadCustomSettings() {
        for (var provider : LanguageCodeStyleSettingsProvider.getAllProviders()) registerCustomSettings(provider);
        for (var provider : CodeStyleSettingsProvider.EXTENSION_POINT_NAME.getExtensionList()) registerCustomSettings(provider);
    }

    public synchronized void registerCustomSettings(CustomCodeStyleSettingsFactory factory) {
        if (customFactories.containsKey(factory)) return;
        customFactories.put(factory, null);
        try {
            var settings = factory.createCustomSettings(this);
            if (settings != null) {
                if (settings.getContainer() != this) settings = settings.copyFor(this);
                var type = settings.getClass();
                custom.putIfAbsent(type, settings);
                customFactories.put(factory, type);
            }
        } catch (RuntimeException | LinkageError failure) {
            customFactories.remove(factory);
            throw failure;
        }
    }

    public synchronized void removeCustomSettings(CustomCodeStyleSettingsFactory factory) {
        var type = customFactories.remove(factory);
        if (type != null && !customFactories.containsValue(type)) custom.remove(type);
    }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof CodeStyleSettings settings)) return false;
        var left = clone();
        var right = settings.clone();
        return CodeStyleFields.equal(left, right) && left.OTHER_INDENT_OPTIONS.equals(right.OTHER_INDENT_OPTIONS)
                && left.common.equals(right.common) && left.additionalIndents.equals(right.additionalIndents)
                && left.custom.equals(right.custom) && left.softMargins.equals(right.softMargins)
                && left.repeatAnnotations.equals(right.repeatAnnotations);
    }

    @Override public synchronized int hashCode() {
        return Objects.hash(CodeStyleFields.hash(this), OTHER_INDENT_OPTIONS, common, additionalIndents, custom,
                softMargins, repeatAnnotations);
    }

    @Override public synchronized CodeStyleSettings clone() {
        var copy = new CodeStyleSettings(loadExtensions, false);
        copy.replaceFrom(this);
        return copy;
    }

    public void copyFrom(CodeStyleSettings source) {
        if (source == this) return;
        var snapshot = source.clone();
        synchronized (this) { replaceFrom(snapshot); }
        tracker.incModificationCount();
    }

    private void replaceFrom(CodeStyleSettings source) {
        CodeStyleFields.copy(source, this);
        fallback.copyFrom(source.fallback);
        OTHER_INDENT_OPTIONS.copyFrom(source.OTHER_INDENT_OPTIONS);
        common.clear();
        source.common.forEach((id, options) -> common.put(id, options.clone(this)));
        additionalIndents.clear();
        source.additionalIndents.forEach((type, options) -> additionalIndents.put(type, options.copy()));
        custom.clear();
        source.custom.forEach((type, settings) -> custom.put(type, settings.copyFor(this)));
        customFactories.clear();
        customFactories.putAll(source.customFactories);
        softMargins = source.softMargins;
        repeatAnnotations = source.repeatAnnotations;
        parent = source.parent;
        version = source.version;
    }

    public void clearCodeStyleSettings() { copyFrom(new CodeStyleSettings(loadExtensions, false)); }

    public synchronized void readExternal(Element element) throws InvalidDataException {
        var snapshot = clone();
        snapshot.readOptions(element);
        replaceFrom(snapshot);
        tracker.incModificationCount();
    }

    private void readOptions(Element element) {
        try {
            CodeStyleFields.read(element, this);
            version = Integer.parseInt(element.getAttributeValue(VERSION_ATTR, Integer.toString(CURR_VERSION)));
            softMargins = CodeStyleFields.readMargins(element, softMargins);
            var indent = element.getChild("indentOptions");
            if (indent != null) OTHER_INDENT_OPTIONS.readExternal(indent);
            for (var child : element.getChildren("codeStyleSettings")) {
                var id = child.getAttributeValue("language");
                if (id == null) continue;
                var settings = getCommonSettings(id);
                if (settings == null || !settings.getLanguage().getID().equals(id)) {
                    var language = Language.findLanguageByID(id);
                    if (language == null) continue;
                    settings = new CommonCodeStyleSettings(language);
                    settings.setRootSettings(this);
                    common.put(id, settings);
                }
                settings.readExternal(child);
            }
            if (loadExtensions) loadCustomSettings();
            for (var settings : custom.values()) settings.readExternal(element);
        } catch (IllegalArgumentException error) { throw new InvalidDataException(error); }
    }

    public synchronized void writeExternal(Element element) throws WriteExternalException {
        element.setAttribute(VERSION_ATTR, Integer.toString(CURR_VERSION));
        CodeStyleFields.write(element, this, new CodeStyleSettings(false, false));
        CodeStyleFields.writeMargins(element, softMargins);
        var indent = new Element("indentOptions");
        OTHER_INDENT_OPTIONS.serialize(indent, new IndentOptions());
        if (!indent.getChildren().isEmpty()) element.addContent(indent);
        for (var entry : common.entrySet()) {
            var child = new Element("codeStyleSettings").setAttribute("language", entry.getKey());
            var settings = entry.getValue();
            settings.writeExternal(child, loadExtensions ? LanguageCodeStyleProvider.forLanguage(settings.getLanguage()) : null);
            if (!child.getChildren().isEmpty()) element.addContent(child);
        }
        var defaults = new CodeStyleSettings(loadExtensions, false);
        for (var factory : customFactories.keySet()) defaults.registerCustomSettings(factory);
        for (var settings : custom.values()) settings.writeExternal(element, defaults.custom.get(settings.getClass()));
    }
}
