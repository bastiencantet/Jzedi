package com.intellij.openapi.roots;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.openapi.roots.libraries.Library;
import com.intellij.openapi.roots.libraries.LibraryTablesRegistrar;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

public class ModuleRootManager extends RootModelView {
    private final Module module;
    private State state = new State(List.of(), List.of(), null, null, true, false);
    private long revision;

    protected ModuleRootManager(Module module) { this.module = module; }

    public static ModuleRootManager getInstance(Module module) {
        if (module.isDisposed() || !ProjectRootAccess.owns(module.getProject()))
            throw new IllegalStateException("The module roots are closed or belong to another worker");
        return module.getService(ModuleRootManager.class);
    }

    @Override public Module getModule() { return module; }
    @Override synchronized State state() {
        if (module.isDisposed() || !ProjectRootAccess.owns(module.getProject())) return State.EMPTY;
        if (state.configured() || !ModuleManager.isWorkspaceModule(module)) return state;
        var root = ProjectRootAccess.workspaceRoot(module.getProject());
        return root == null ? state : new State(List.of(new ContentData(Root.of(root), List.of(), List.of(), List.of())),
                state.orders(), state.sdk(), state.sdkName(), state.inherited(), false);
    }
    public boolean hasExplicitContentModel() { return state().configured(); }
    public ModuleFileIndex getFileIndex() { return new ScopedModuleFileIndex(module); }
    public Module[] getDependencies() { return getModuleDependencies(); }
    public Module[] getDependencies(boolean tests) { return getModuleDependencies(tests); }
    public boolean isDependsOn(Module dependency) { return Arrays.asList(getDependencies()).contains(dependency); }

    public synchronized ModifiableRootModel getModifiableModel() {
        if (module.isDisposed() || !ProjectRootAccess.owns(module.getProject()))
            throw new IllegalStateException("The module is closed or belongs to another worker");
        return new Edit(this, revision, state());
    }

    private static final class Edit extends RootModelView implements ModifiableRootModel {
        private final ModuleRootManager owner;
        private final long revision;
        private final State original;
        private final List<Content> contents = new ArrayList<>();
        private final List<ScopedOrder> orders = new ArrayList<>();
        private Sdk sdk;
        private String sdkName;
        private boolean inherited;
        private boolean closed;

        Edit(ModuleRootManager owner, long revision, State original) {
            this.owner = owner;
            this.revision = revision;
            this.original = original;
            for (var content : original.contents()) contents.add(new Content(this, content, this::requireWritable));
            for (var order : original.orders()) orders.add(scopedOrder(this, order, this::requireWritable));
            sdk = original.sdk();
            sdkName = original.sdkName();
            inherited = original.inherited();
        }

        @Override public Module getModule() { return owner.getModule(); }
        @Override public Project getProject() { return getModule().getProject(); }

        @Override State state() {
            return new State(contents.stream().map(Content::data).toList(), orders.stream().map(ScopedOrder::data).toList(),
                    sdk, sdkName, inherited, original.configured() || !sameContent());
        }

        private boolean sameContent() {
            return original.contents().equals(contents.stream().map(Content::data).toList());
        }

        @Override public ContentEntry[] getContentEntries() { return contents.toArray(ContentEntry[]::new); }
        @Override List<ScopedOrder> dependencyEntries() { return orders; }

        @Override public ContentEntry addContentEntry(VirtualFile file) { return add(Root.of(file)); }
        @Override public ContentEntry addContentEntry(String url) { return add(Root.of(url)); }

        private ContentEntry add(Root root) {
            requireWritable();
            for (var content : contents) if (content.getUrl().equals(root.url())) return content;
            var content = new Content(this, new ContentData(root, List.of(), List.of(), List.of()), this::requireWritable);
            contents.add(content);
            return content;
        }

        @Override public void removeContentEntry(ContentEntry entry) {
            requireWritable();
            if (!contents.remove(entry)) throw new IllegalArgumentException("The content entry belongs to a different root model");
        }

        @Override public ModuleOrderEntry addModuleOrderEntry(Module module) {
            requireWritable();
            if (module.isDisposed() || module.getProject() != getProject() || module == getModule())
                throw new IllegalArgumentException("Expected another module in the same project");
            var existing = findModuleOrderEntry(module);
            return existing == null ? (ModuleOrderEntry) addOrder(OrderData.module(module, module.getName())) : existing;
        }

        @Override public ModuleOrderEntry addInvalidModuleEntry(String name) {
            requireWritable();
            return (ModuleOrderEntry) addOrder(OrderData.module(null, Objects.requireNonNull(name)));
        }

        @Override public LibraryOrderEntry addLibraryEntry(Library library) {
            requireWritable();
            var existing = findLibraryOrderEntry(library);
            if (existing != null) return existing;
            var tables = LibraryTablesRegistrar.getInstance();
            String level = List.of(tables.getLibraryTable(getProject()).getLibraries()).contains(library)
                    ? LibraryTablesRegistrar.PROJECT_LEVEL : LibraryTablesRegistrar.APPLICATION_LEVEL;
            return (LibraryOrderEntry) addOrder(OrderData.library(Objects.requireNonNull(library), library.getName(), level));
        }

        @Override public LibraryOrderEntry addInvalidLibrary(String name, String level) {
            requireWritable();
            return (LibraryOrderEntry) addOrder(OrderData.library(null, Objects.requireNonNull(name), Objects.requireNonNull(level)));
        }

        @Override public ModuleOrderEntry findModuleOrderEntry(Module module) {
            for (var order : orders) if (order instanceof ModuleOrderEntry entry && entry.getModule() == module) return entry;
            return null;
        }

        @Override public LibraryOrderEntry findLibraryOrderEntry(Library library) {
            for (var order : orders) if (order instanceof LibraryOrderEntry entry && entry.getLibrary() == library) return entry;
            return null;
        }

        @Override public void addOrderEntry(OrderEntry entry) {
            requireWritable();
            if (!(entry instanceof ScopedOrder order) || order.getOwnerModule() != getModule())
                throw new IllegalArgumentException("The order entry belongs to another module");
            if (!orders.contains(order)) addOrder(order.data());
        }

        private ScopedOrder addOrder(OrderData data) {
            var order = scopedOrder(this, data, this::requireWritable);
            orders.add(order);
            return order;
        }

        @Override public void removeOrderEntry(OrderEntry entry) {
            requireWritable();
            if (!orders.remove(entry)) throw new IllegalArgumentException("The dependency does not belong to this root edit");
        }

        @Override public void rearrangeOrderEntries(OrderEntry[] ordered) {
            requireWritable();
            var options = new LinkedHashSet<>(List.of(ordered));
            if (options.size() != ordered.length || !options.containsAll(orders))
                throw new IllegalArgumentException("Expected a permutation of this model's order entries");
            var dependencies = new ArrayList<ScopedOrder>();
            for (var entry : ordered) if (orders.contains(entry)) dependencies.add((ScopedOrder) entry);
            orders.clear();
            orders.addAll(dependencies);
        }

        @Override public void clear() {
            requireWritable();
            contents.clear();
            orders.clear();
            inheritSdk();
        }

        @Override public void setSdk(Sdk value) {
            requireWritable();
            sdk = value;
            sdkName = value == null ? null : value.getName();
            inherited = false;
        }
        @Override public void setInvalidSdk(String name, String type) {
            requireWritable();
            sdk = null;
            sdkName = name;
            inherited = false;
        }
        @Override public void inheritSdk() { requireWritable(); sdk = null; sdkName = null; inherited = true; }
        @Override public String getSdkName() { return inherited ? ProjectRootManager.getInstance(getProject()).getProjectSdkName() : sdkName; }

        @Override public void commit() {
            requireWritable();
            var candidate = state();
            boolean changed;
            synchronized (owner) {
                if (owner.revision != revision) throw new IllegalStateException("The module roots changed during editing");
                changed = !candidate.equals(original);
                if (changed) {
                    owner.state = candidate;
                    owner.revision++;
                }
                closed = true;
            }
            if (changed && ModuleManager.getInstance(getProject()).findModuleByName(getModule().getName()) == getModule())
                ProjectRootManager.fireRootsChanged(getProject());
        }

        @Override public void dispose() { closed = true; }
        @Override public boolean isChanged() { return !closed && !state().equals(original); }
        @Override public boolean isWritable() { return !closed && !getModule().isDisposed() && ProjectRootAccess.owns(getProject()); }
        @Override public boolean isDisposed() { return !isWritable(); }
        private void requireWritable() {
            if (!isWritable()) throw new IllegalStateException("The module root edit is closed or belongs to another worker");
        }
    }
}

abstract class RootModelView implements ModuleRootModel {
    record Root(String url, VirtualFile memoryFile) {
        static Root of(VirtualFile file) {
            Objects.requireNonNull(file);
            return new Root(file.getUrl(), file.isInLocalFileSystem() ? null : file);
        }
        static Root of(String url) {
            Objects.requireNonNull(url);
            if (url.isBlank()) throw new IllegalArgumentException("A root URL is required");
            return new Root(url, null);
        }
        VirtualFile file() {
            var file = memoryFile == null ? VirtualFileManager.getInstance().findFileByUrl(url) : memoryFile;
            return file != null && file.isValid() ? file : null;
        }
    }

    record SourceData(Root root, boolean test, String packagePrefix) {}
    record ContentData(Root root, List<SourceData> sources, List<Root> excludes, List<String> patterns) {}
    record State(List<ContentData> contents, List<OrderData> orders, Sdk sdk, String sdkName, boolean inherited, boolean configured) {
        static final State EMPTY = new State(List.of(), List.of(), null, null, false, false);
    }
    enum OrderKind { MODULE, LIBRARY }
    record OrderData(OrderKind kind, Module module, Library library, String name, String level,
                     DependencyScope scope, boolean exported, boolean testOutput) {
        static OrderData module(Module value, String name) {
            return new OrderData(OrderKind.MODULE, value, null, name, null, DependencyScope.COMPILE, false, false);
        }
        static OrderData library(Library value, String name, String level) {
            return new OrderData(OrderKind.LIBRARY, null, value, name, level, DependencyScope.COMPILE, false, false);
        }
    }

    abstract State state();

    private static final Runnable READ_ONLY = () -> { throw new IllegalStateException("The committed module roots are read-only"); };

    List<ScopedOrder> dependencyEntries() {
        return state().orders.stream().map(order -> scopedOrder(this, order, READ_ONLY)).toList();
    }

    @Override public ContentEntry[] getContentEntries() {
        return state().contents.stream().map(data -> new Content(this, data, READ_ONLY)).toArray(ContentEntry[]::new);
    }

    @Override public OrderEntry[] getOrderEntries() {
        if (getModule().isDisposed() || !ProjectRootAccess.owns(getModule().getProject())) return OrderEntry.EMPTY_ARRAY;
        var entries = new ArrayList<OrderEntry>();
        if (getSdk() != null || state().sdkName != null) entries.add(new SdkOrder(this));
        entries.add(new SourceOrder(this));
        entries.addAll(dependencyEntries());
        return entries.toArray(OrderEntry[]::new);
    }

    @Override public Sdk getSdk() {
        if (getModule().isDisposed() || !ProjectRootAccess.owns(getModule().getProject())) return null;
        var current = state();
        return current.inherited ? ProjectRootManager.getInstance(getModule().getProject()).getProjectSdk() : current.sdk;
    }
    @Override public boolean isSdkInherited() { return state().inherited; }
    @Override public VirtualFile[] getContentRoots() { return files(state().contents.stream().map(ContentData::root).toList()); }
    @Override public String[] getContentRootUrls() { return urls(state().contents.stream().map(ContentData::root).toList()); }
    @Override public VirtualFile[] getExcludeRoots() { return files(exclusions()); }
    @Override public String[] getExcludeRootUrls() { return urls(exclusions()); }
    @Override public VirtualFile[] getSourceRoots() { return getSourceRoots(true); }
    @Override public VirtualFile[] getSourceRoots(boolean tests) { return files(sourceRoots(tests)); }
    @Override public String[] getSourceRootUrls() { return getSourceRootUrls(true); }
    @Override public String[] getSourceRootUrls(boolean tests) { return urls(sourceRoots(tests)); }

    private List<Root> exclusions() { return state().contents.stream().flatMap(content -> content.excludes.stream()).toList(); }
    private List<Root> sourceRoots(boolean tests) {
        return state().contents.stream().flatMap(content -> content.sources.stream())
                .filter(source -> tests || !source.test).map(SourceData::root).toList();
    }
    private static VirtualFile[] files(List<Root> roots) {
        return roots.stream().map(Root::file).filter(Objects::nonNull).distinct().toArray(VirtualFile[]::new);
    }
    private static String[] urls(List<Root> roots) { return roots.stream().map(Root::url).distinct().toArray(String[]::new); }

    @Override public <R> R processOrder(RootPolicy<R> policy, R initial) {
        R result = initial;
        for (var entry : getOrderEntries()) result = entry.accept(policy, result);
        return result;
    }

    @Override public OrderEnumerator orderEntries() { return OrderEnumerator.forModel(this); }
    @Override public String[] getDependencyModuleNames() {
        return dependencyEntries().stream().filter(ModuleOrderEntry.class::isInstance).map(ModuleOrderEntry.class::cast)
                .map(ModuleOrderEntry::getModuleName).distinct().toArray(String[]::new);
    }
    @Override public Module[] getModuleDependencies() { return getModuleDependencies(true); }
    @Override public Module[] getModuleDependencies(boolean tests) {
        return dependencyEntries().stream().filter(ModuleOrderEntry.class::isInstance).map(ModuleOrderEntry.class::cast)
                .filter(entry -> tests || entry.getScope() != DependencyScope.TEST).map(ModuleOrderEntry::getModule)
                .filter(Objects::nonNull).distinct().toArray(Module[]::new);
    }
    @Override public <T> T getModuleExtension(Class<T> type) { return null; }

    static final class Content implements ContentEntry {
        private final ModuleRootModel parent;
        private final Root root;
        private final List<Source> sources = new ArrayList<>();
        private final List<Excluded> excludes = new ArrayList<>();
        private final List<String> patterns;
        private final Runnable edit;

        Content(ModuleRootModel parent, ContentData content, Runnable edit) {
            this.parent = parent;
            this.edit = edit;
            root = content.root;
            for (var source : content.sources) sources.add(new Source(this, source, edit));
            for (var excluded : content.excludes) excludes.add(new Excluded(this, excluded));
            patterns = new ArrayList<>(content.patterns);
        }

        ContentData data() {
            return new ContentData(root, sources.stream().map(Source::data).toList(),
                    excludes.stream().map(Excluded::root).toList(), List.copyOf(patterns));
        }

        @Override public ModuleRootModel getRootModel() { return parent; }
        @Override public boolean isSynthetic() { return false; }
        @Override public String getUrl() { return root.url; }
        @Override public VirtualFile getFile() { return root.file(); }
        @Override public SourceFolder[] getSourceFolders() { return sources.toArray(SourceFolder[]::new); }
        @Override public ExcludeFolder[] getExcludeFolders() { return excludes.toArray(ExcludeFolder[]::new); }
        @Override public SourceFolder addSourceFolder(VirtualFile file, boolean tests) { return addSourceFolder(file, tests, ""); }
        @Override public SourceFolder addSourceFolder(VirtualFile file, boolean tests, String prefix) { return source(Root.of(file), tests, prefix); }
        @Override public SourceFolder addSourceFolder(String url, boolean tests) { return source(Root.of(url), tests, ""); }

        private SourceFolder source(Root file, boolean test, String prefix) {
            edit.run();
            validateChild(file);
            for (var candidate : sources) {
                if (candidate.getUrl().equals(file.url) && candidate.isTestSource() == test) return candidate;
            }
            var result = new Source(this, new SourceData(file, test, Objects.requireNonNull(prefix)), edit);
            sources.add(result);
            return result;
        }

        private void validateChild(Root file) {
            var parent = root.file();
            var child = file.file();
            String prefix = root.url.endsWith("/") ? root.url : root.url + "/";
            if (parent != null && child != null ? !ProjectRootAccess.contains(parent, child)
                    : !file.url.equals(root.url) && !file.url.startsWith(prefix))
                throw new IllegalArgumentException("Folder lies outside its content entry: " + file.url);
        }

        @Override public void removeSourceFolder(SourceFolder folder) {
            edit.run();
            if (!sources.remove(folder)) throw new IllegalArgumentException("Source folder belongs to a different content entry");
        }
        @Override public void clearSourceFolders() { edit.run(); sources.clear(); }
        @Override public ExcludeFolder addExcludeFolder(VirtualFile file) { return exclude(Root.of(file)); }
        @Override public ExcludeFolder addExcludeFolder(String url) { return exclude(Root.of(url)); }

        private ExcludeFolder exclude(Root file) {
            edit.run();
            validateChild(file);
            for (var candidate : excludes) if (candidate.getUrl().equals(file.url)) return candidate;
            var result = new Excluded(this, file);
            excludes.add(result);
            return result;
        }

        @Override public void removeExcludeFolder(ExcludeFolder folder) {
            edit.run();
            if (!excludes.remove(folder)) throw new IllegalArgumentException("Excluded folder belongs to a different content entry");
        }
        @Override public boolean removeExcludeFolder(String url) {
            edit.run();
            return excludes.removeIf(folder -> folder.getUrl().equals(url));
        }
        @Override public void clearExcludeFolders() { edit.run(); excludes.clear(); }
        @Override public List<String> getExcludePatterns() { return List.copyOf(patterns); }
        @Override public void addExcludePattern(String pattern) {
            edit.run();
            var value = validatePattern(pattern);
            if (!patterns.contains(value)) patterns.add(value);
        }
        @Override public void removeExcludePattern(String pattern) { edit.run(); patterns.remove(pattern); }
        @Override public void setExcludePatterns(List<String> value) {
            edit.run();
            var checked = value.stream().map(Content::validatePattern).distinct().toList();
            patterns.clear();
            patterns.addAll(checked);
        }

        private static String validatePattern(String pattern) {
            java.nio.file.FileSystems.getDefault().getPathMatcher("glob:" + pattern);
            return pattern;
        }
    }

    private record Excluded(Content entry, Root root) implements ExcludeFolder {
        @Override public ContentEntry getContentEntry() { return entry; }
        @Override public boolean isSynthetic() { return false; }
        @Override public String getUrl() { return root.url; }
        @Override public VirtualFile getFile() { return root.file(); }
    }

    private static final class Source implements SourceFolder {
        private final Content entry;
        private final Root root;
        private final boolean test;
        private final Runnable edit;
        private String prefix;

        Source(Content entry, SourceData data, Runnable edit) {
            this.entry = entry;
            this.edit = edit;
            root = data.root;
            test = data.test;
            prefix = data.packagePrefix;
        }
        SourceData data() { return new SourceData(root, test, prefix); }
        @Override public ContentEntry getContentEntry() { return entry; }
        @Override public boolean isSynthetic() { return false; }
        @Override public String getUrl() { return root.url; }
        @Override public VirtualFile getFile() { return root.file(); }
        @Override public boolean isTestSource() { return test; }
        @Override public String getPackagePrefix() { return prefix; }
        @Override public void setPackagePrefix(String value) { edit.run(); prefix = Objects.requireNonNull(value); }
    }

    static ScopedOrder scopedOrder(RootModelView model, OrderData data, Runnable edit) {
        return data.kind == OrderKind.MODULE ? new ModuleOrder(model, data, edit) : new LibraryOrder(model, data, edit);
    }

    abstract static class ScopedOrder implements ExportableOrderEntry {
        protected final RootModelView model;
        protected final Runnable edit;
        protected OrderData order;

        ScopedOrder(RootModelView model, OrderData data, Runnable edit) {
            this.model = model;
            this.order = data;
            this.edit = edit;
        }
        OrderData data() { return order; }
        @Override public Module getOwnerModule() { return model.getModule(); }
        @Override public boolean isSynthetic() { return false; }
        @Override public String getPresentableName() { return order.name; }
        @Override public boolean isExported() { return order.exported; }
        @Override public DependencyScope getScope() { return order.scope; }
        @Override public void setExported(boolean value) {
            edit.run();
            order = new OrderData(order.kind, order.module, order.library, order.name, order.level, order.scope, value, order.testOutput);
        }
        @Override public void setScope(DependencyScope scope) {
            edit.run();
            order = new OrderData(order.kind, order.module, order.library, order.name, order.level, Objects.requireNonNull(scope),
                    order.exported, order.testOutput);
        }
    }

    private static final class ModuleOrder extends ScopedOrder implements ModuleOrderEntry {
        ModuleOrder(RootModelView model, OrderData data, Runnable edit) { super(model, data, edit); }
        @Override public Module getModule() {
            var project = getOwnerModule().getProject();
            if (getOwnerModule().isDisposed() || !ProjectRootAccess.owns(project)) return null;
            if (order.module != null) return order.module.isDisposed() ? null : order.module;
            return ModuleManager.getInstance(project).findModuleByName(order.name);
        }
        @Override public String getModuleName() {
            var resolved = getModule();
            return resolved == null ? order.name : resolved.getName();
        }
        @Override public String getPresentableName() { return getModuleName(); }
        @Override public boolean isValid() { return getModule() != null; }
        @Override public boolean isProductionOnTestDependency() { return order.testOutput; }
        @Override public void setProductionOnTestDependency(boolean value) {
            edit.run();
            order = new OrderData(order.kind, order.module, order.library, order.name, order.level, order.scope, order.exported, value);
        }
        @Override public VirtualFile[] getFiles(OrderRootType type) {
            var dependency = getModule();
            return dependency != null && type == OrderRootType.SOURCES
                    ? ModuleRootManager.getInstance(dependency).getSourceRoots() : VirtualFile.EMPTY_ARRAY;
        }
        @Override public <R> R accept(RootPolicy<R> policy, R initial) { return policy.visitModuleOrderEntry(this, initial); }
    }

    private static final class LibraryOrder extends ScopedOrder implements LibraryOrderEntry {
        LibraryOrder(RootModelView model, OrderData data, Runnable edit) { super(model, data, edit); }
        @Override public Library getLibrary() {
            if (getOwnerModule().isDisposed() || !ProjectRootAccess.owns(getOwnerModule().getProject())) return null;
            if (order.library != null) return order.library;
            var tables = LibraryTablesRegistrar.getInstance();
            var table = LibraryTablesRegistrar.PROJECT_LEVEL.equals(order.level)
                    ? tables.getLibraryTable(getOwnerModule().getProject()) : tables.getLibraryTable();
            return table.getLibraryByName(order.name);
        }
        @Override public boolean isModuleLevel() { return "module".equals(order.level); }
        @Override public String getLibraryLevel() { return order.level; }
        @Override public String getLibraryName() { return order.name; }
        @Override public boolean isValid() { return getLibrary() != null; }
        @Override public VirtualFile[] getRootFiles(OrderRootType type) {
            var library = getLibrary();
            return library == null ? VirtualFile.EMPTY_ARRAY : library.getFiles(type);
        }
        @Override public String[] getRootUrls(OrderRootType type) {
            var library = getLibrary();
            return library == null ? new String[0] : library.getUrls(type);
        }
        @Override public <R> R accept(RootPolicy<R> policy, R initial) { return policy.visitLibraryOrderEntry(this, initial); }
    }

    private record SourceOrder(RootModelView model) implements ModuleSourceOrderEntry {
        @Override public Module getOwnerModule() { return model.getModule(); }
        @Override public boolean isSynthetic() { return true; }
        @Override public boolean isValid() { return !model.getModule().isDisposed(); }
        @Override public String getPresentableName() { return model.getModule().getName(); }
        @Override public VirtualFile[] getFiles(OrderRootType type) {
            return type == OrderRootType.SOURCES ? model.getSourceRoots() : VirtualFile.EMPTY_ARRAY;
        }
        @Override public <R> R accept(RootPolicy<R> policy, R initial) { return policy.visitModuleSourceOrderEntry(this, initial); }
    }

    private record SdkOrder(RootModelView model) implements JdkOrderEntry {
        @Override public Module getOwnerModule() { return model.getModule(); }
        @Override public boolean isSynthetic() { return true; }
        @Override public boolean isValid() { return getJdk() != null; }
        @Override public Sdk getJdk() { return model.getSdk(); }
        @Override public String getJdkName() { var sdk = getJdk(); return sdk == null ? model.state().sdkName : sdk.getName(); }
        @Override public String getPresentableName() { var name = getJdkName(); return name == null ? "SDK" : name; }
        @Override public VirtualFile[] getRootFiles(OrderRootType type) {
            var sdk = getJdk();
            return sdk == null ? VirtualFile.EMPTY_ARRAY : sdk.getRootProvider().getFiles(type);
        }
        @Override public String[] getRootUrls(OrderRootType type) {
            var sdk = getJdk();
            return sdk == null ? new String[0] : sdk.getRootProvider().getUrls(type);
        }
        @Override public <R> R accept(RootPolicy<R> policy, R initial) { return policy.visitJdkOrderEntry(this, initial); }
    }
}
