package com.intellij.openapi.module;

import com.intellij.ide.highlighter.XmlFileType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ContentEntry;
import com.intellij.openapi.roots.DependencyScope;
import com.intellij.openapi.roots.ModifiableRootModel;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.ProjectRootAccess;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.SimpleModificationTracker;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.graph.Graph;
import com.intellij.util.messages.MessageBus;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import kotlin.coroutines.Continuation;
import kotlin.jvm.internal.DefaultConstructorMarker;
import org.jdom.JDOMException;
import potpourri.ActionFileAccess;

public abstract class ModuleManager extends SimpleModificationTracker {
    public static final Companion Companion = new Companion(null);

    public static final class Companion {
        public Companion(DefaultConstructorMarker marker) {}
        public ModuleManager getInstance(Project project) { return ModuleManager.getInstance(project); }
        public Object getInstanceAsync(Project project, Continuation<? super ModuleManager> continuation) {
            return getInstance(project);
        }
        public ModuleManager getInstanceIfDefined(Project project) {
            return ProjectRootAccess.owns(project) ? getInstance(project) : null;
        }
    }

    public static final ModuleManager getInstance(Project project) {
        if (!ProjectRootAccess.owns(project)) throw new IllegalStateException("The module project is closed or belongs to another worker");
        return project.getService(ScopedManager.class);
    }

    public abstract Module newModule(String path, String moduleType);
    public final Module newModule(Path path, String moduleType) { return newModule(path.toString(), moduleType); }
    public abstract Module newNonPersistentModule(String name, String moduleType);
    public abstract Module loadModule(String path) throws IOException, JDOMException, ModuleWithNameAlreadyExists;
    public abstract Module loadModule(Path path) throws IOException, ModuleWithNameAlreadyExists;
    public abstract void disposeModule(Module module);
    public abstract Module[] getModules();
    public abstract Module findModuleByName(String name);
    public abstract Module[] getSortedModules();
    public abstract Comparator<Module> moduleDependencyComparator();
    public abstract List<Module> getModuleDependentModules(Module module);
    public abstract boolean isModuleDependent(Module module, Module on);
    public abstract Graph<Module> moduleGraph();
    public abstract Graph<Module> moduleGraph(boolean includeTests);
    public abstract ModifiableModuleModel getModifiableModel();
    public String[] getModuleGroupPath(Module module) { return null; }
    public boolean hasModuleGroups() { return false; }

    /** The workspace module projects the host's base directory until it has explicit roots. */
    public static boolean isWorkspaceModule(Module module) { return module instanceof HostedModule hosted && hosted.workspace; }

    private static final class ScopedManager extends ModuleManager implements Disposable {
        private final Project project;
        private final Application owner = ApplicationManager.getApplication();
        private final ClassLoader loader = potpourri.WindowPool.pluginCallerLoader();
        private List<HostedModule> modules;
        private Map<HostedModule, List<String>> groups = Map.of();
        private volatile boolean disposed;

        private ScopedManager(Project project) {
            this.project = project;
            String name = project.getName();
            modules = project.getBasePath() == null || project.isDefault() ? List.of()
                    : List.of(new HostedModule(this, name, null, null, true));
        }

        private boolean live() {
            return !disposed && !owner.isDisposed() && ProjectRootAccess.owns(project)
                    && potpourri.WindowPool.pluginCallerLoader() == loader;
        }

        private void requireLive() {
            if (!live()) throw new IllegalStateException("The module manager is closed or belongs to another worker");
        }

        @Override public synchronized Module[] getModules() {
            return live() ? modules.stream().filter(module -> !module.isDisposed()).toArray(Module[]::new) : Module.EMPTY_ARRAY;
        }

        @Override public synchronized Module findModuleByName(String name) {
            for (var module : getModules()) if (module.getName().equals(name)) return module;
            return null;
        }

        @Override public Module newModule(String path, String type) {
            var edit = getModifiableModel();
            try {
                var module = edit.newModule(path, type);
                edit.commit();
                return module;
            } finally { edit.dispose(); }
        }

        @Override public Module newNonPersistentModule(String name, String type) {
            var edit = getModifiableModel();
            try {
                var module = edit.newNonPersistentModule(name, type);
                edit.commit();
                return module;
            } finally { edit.dispose(); }
        }

        @Override public Module loadModule(String path) throws IOException, ModuleWithNameAlreadyExists { return loadModule(Path.of(path)); }

        @Override public Module loadModule(Path path) throws IOException, ModuleWithNameAlreadyExists {
            var edit = getModifiableModel();
            try {
                var module = edit.loadModule(path.toString());
                edit.commit();
                return module;
            } finally { edit.dispose(); }
        }

        @Override public void disposeModule(Module module) {
            var edit = getModifiableModel();
            try {
                edit.disposeModule(module);
                edit.commit();
            } finally { edit.dispose(); }
        }

        @Override public synchronized ModifiableModuleModel getModifiableModel() {
            requireLive();
            return new Edit(this);
        }

        @Override public synchronized String[] getModuleGroupPath(Module module) {
            var group = groups.get(module);
            return group == null ? null : group.toArray(String[]::new);
        }

        @Override public synchronized boolean hasModuleGroups() { return !groups.isEmpty(); }

        @Override public Module[] getSortedModules() {
            var nodes = getModules();
            var visited = new LinkedHashSet<Module>();
            var result = new LinkedHashSet<Module>();
            for (var module : nodes) visitDependencies(module, visited, result, true);
            return result.toArray(Module[]::new);
        }

        private void visitDependencies(Module module, Set<Module> visited, Set<Module> result, boolean tests) {
            if (!visited.add(module)) return;
            for (var dependency : ModuleRootManager.getInstance(module).getDependencies(tests))
                visitDependencies(dependency, visited, result, tests);
            result.add(module);
        }

        @Override public Comparator<Module> moduleDependencyComparator() {
            var order = new IdentityHashMap<Module, Integer>();
            var modules = getSortedModules();
            for (int i = 0; i < modules.length; i++) order.put(modules[i], i);
            return Comparator.comparingInt(module -> order.getOrDefault(module, Integer.MAX_VALUE));
        }

        @Override public List<Module> getModuleDependentModules(Module module) {
            requireModule(module);
            var result = new ArrayList<Module>();
            for (var candidate : getModules()) {
                if (candidate != module && ModuleRootManager.getInstance(candidate).isDependsOn(module)) result.add(candidate);
            }
            return List.copyOf(result);
        }

        @Override public boolean isModuleDependent(Module module, Module on) {
            requireModule(module);
            requireModule(on);
            if (module == on) return false;
            var dependencies = new LinkedHashSet<Module>();
            visitDependencies(module, new LinkedHashSet<>(), dependencies, true);
            return dependencies.contains(on);
        }

        @Override public Graph<Module> moduleGraph() { return moduleGraph(true); }

        @Override public Graph<Module> moduleGraph(boolean includeTests) {
            var snapshot = List.of(getModules());
            var incoming = new IdentityHashMap<Module, List<Module>>();
            var outgoing = new IdentityHashMap<Module, List<Module>>();
            for (var module : snapshot) incoming.put(module, List.of(ModuleRootManager.getInstance(module).getDependencies(includeTests)));
            for (var module : snapshot) {
                var dependents = snapshot.stream().filter(candidate -> incoming.get(candidate).contains(module)).toList();
                outgoing.put(module, dependents);
            }
            return new Graph<>() {
                @Override public Collection<Module> getNodes() { return snapshot; }
                @Override public Iterator<Module> getIn(Module module) { return incoming.getOrDefault(module, List.of()).iterator(); }
                @Override public Iterator<Module> getOut(Module module) { return outgoing.getOrDefault(module, List.of()).iterator(); }
            };
        }

        private HostedModule requireModule(Module module) {
            if (!(module instanceof HostedModule hosted) || hosted.owner != this || hosted.isDisposed())
                throw new IllegalArgumentException("The module does not belong to this project");
            return hosted;
        }

        @Override public void dispose() {
            List<HostedModule> retired;
            synchronized (this) {
                if (disposed) return;
                disposed = true;
                retired = modules;
                modules = List.of();
                groups = Map.of();
            }
            retired.forEach(HostedModule::dispose);
        }
    }

    private static final class HostedModule extends UserDataHolderBase implements Module {
        private final ScopedManager owner;
        private final Path path;
        private final boolean workspace;
        private final MessageBus bus;
        private final Map<String, String> options = new java.util.concurrent.ConcurrentHashMap<>();
        private volatile String name;
        private volatile boolean disposed;

        HostedModule(ScopedManager owner, String name, Path path, String type, boolean workspace) {
            this.owner = owner;
            this.name = name;
            this.path = path;
            this.workspace = workspace;
            if (type != null) options.put(ELEMENT_TYPE, type);
            bus = MessageBus.createChild(owner.project.getMessageBus(), ignored -> List.of(), () -> !isDisposed());
        }

        @Override public String getName() { return name; }
        @Override public Project getProject() { return owner.project; }
        @Override public Path getModuleNioFile() { return path; }
        @Override public String getModuleFilePath() { return path == null ? "" : path.toString(); }
        @Override public VirtualFile getModuleFile() {
            return path == null || isDisposed() || !owner.live() ? null : VirtualFileManager.getInstance().findFileByNioPath(path);
        }
        @Override public String getExternalProjectPath() { return workspace ? owner.project.getBasePath() : null; }
        @Override public MessageBus getMessageBus() { return bus; }
        @Override public boolean isDisposed() { return disposed || owner.disposed || owner.project.isDisposed(); }
        @Override public String getOptionValue(String key) { return options.get(key); }
        @Override public void setOption(String key, String value) {
            owner.requireLive();
            if (isDisposed()) throw new IllegalStateException("The module is closed");
            if (value == null) options.remove(key);
            else options.put(key, value);
        }
        @Override public void dispose() {
            disposed = true;
            bus.dispose();
            options.clear();
            clearUserData();
        }
    }

    private static final class Edit implements ModifiableModuleModel {
        private final ScopedManager owner;
        private final long revision;
        private final LinkedHashMap<HostedModule, String> names = new LinkedHashMap<>();
        private final Map<HostedModule, List<String>> groups;
        private final List<HostedModule> added = new ArrayList<>();
        private boolean closed;

        Edit(ScopedManager owner) {
            this.owner = owner;
            revision = owner.getModificationCount();
            for (var module : owner.modules) if (!module.isDisposed()) names.put(module, module.getName());
            groups = new IdentityHashMap<>(owner.groups);
        }

        @Override public Project getProject() { return owner.project; }
        @Override public Module[] getModules() { requireOpen(); return names.keySet().toArray(Module[]::new); }
        @Override public Module findModuleByName(String name) {
            requireOpen();
            for (var entry : names.entrySet()) if (entry.getValue().equals(name)) return entry.getKey();
            return null;
        }

        @Override public Module newModule(String path, String type) {
            var file = modulePath(path);
            String name = file.getFileName().toString();
            if (name.endsWith(".iml")) name = name.substring(0, name.length() - 4);
            return add(name, file, type);
        }

        @Override public Module newNonPersistentModule(String name, String type) { return add(name, null, type); }

        private HostedModule add(String name, Path path, String type) {
            requireOpen();
            validateName(name);
            if (findModuleByName(name) != null) throw new IllegalArgumentException("Module already exists: " + name);
            var module = new HostedModule(owner, name, path, type, false);
            names.put(module, name);
            added.add(module);
            return module;
        }

        private Path modulePath(String name) {
            var path = Path.of(name);
            var base = owner.project.getBasePath();
            if (!path.isAbsolute() && base != null) path = Path.of(base).resolve(path);
            if (!path.isAbsolute() || path.getFileName() == null) throw new IllegalArgumentException("Expected a module file path");
            return path.normalize();
        }

        @Override public Module loadModule(String path) throws IOException, ModuleWithNameAlreadyExists {
            requireOpen();
            var modulePath = modulePath(path);
            ActionFileAccess.checkLookup(modulePath);
            var base = ProjectRootAccess.workspaceRoot(owner.project);
            var file = VirtualFileManager.getInstance().findFileByNioPath(modulePath);
            if (file == null || file.isDirectory() || !ProjectRootAccess.contains(base, file))
                throw new IOException("Module file is outside the project or unavailable: " + modulePath);
            String name = file.getNameWithoutExtension();
            if (findModuleByName(name) != null) throw new ModuleWithNameAlreadyExists(name, "Module already exists: " + name);
            byte[] data;
            try (var input = ActionFileAccess.openPreview(file)) { data = input.readNBytes(1_048_577); }
            if (data.length > 1_048_576) throw new IOException("Module file exceeds the in-memory limit");
            String text = java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString();
            var psi = (XmlFile) PsiFileFactory.getInstance(owner.project).createFileFromText(file.getName(), XmlFileType.INSTANCE, text);
            var tag = psi.getRootTag();
            if (tag == null || !tag.getName().equals("module")) throw new IOException("Expected an IntelliJ module document");
            var module = add(name, modulePath, tag.getAttributeValue("type"));
            try {
                var roots = ModuleRootManager.getInstance(module).getModifiableModel();
                try {
                    importRoots(roots, tag, modulePath.getParent());
                    roots.commit();
                } finally { roots.dispose(); }
                return module;
            } catch (RuntimeException | Error failure) {
                names.remove(module);
                added.remove(module);
                module.dispose();
                throw failure;
            }
        }

        private void importRoots(ModifiableRootModel model, XmlTag file, Path directory) {
            for (var component : file.findSubTags("component")) {
                if (!"NewModuleRootManager".equals(component.getAttributeValue("name"))) continue;
                for (var content : component.findSubTags("content")) {
                    String url = rootUrl(content, directory);
                    if (url == null) continue;
                    ContentEntry entry = model.addContentEntry(url);
                    for (var source : content.findSubTags("sourceFolder")) {
                        String root = rootUrl(source, directory);
                        if (root == null) continue;
                        var folder = entry.addSourceFolder(root, "true".equals(source.getAttributeValue("isTestSource")));
                        var prefix = source.getAttributeValue("packagePrefix");
                        if (prefix != null) folder.setPackagePrefix(prefix);
                    }
                    for (var exclude : content.findSubTags("excludeFolder")) {
                        String excluded = rootUrl(exclude, directory);
                        if (excluded != null) entry.addExcludeFolder(excluded);
                    }
                }
                for (var entry : component.findSubTags("orderEntry")) {
                    if (!"module".equals(entry.getAttributeValue("type"))) continue;
                    String dependency = entry.getAttributeValue("module-name");
                    if (dependency == null) continue;
                    var target = findModuleByName(dependency);
                    var added = target == null ? model.addInvalidModuleEntry(dependency) : model.addModuleOrderEntry(target);
                    added.setExported(entry.getAttribute("exported") != null);
                    String scope = entry.getAttributeValue("scope");
                    if (scope != null) {
                        for (var value : DependencyScope.values()) if (value.name().equals(scope)) added.setScope(value);
                    }
                }
            }
        }

        private static String rootUrl(XmlTag tag, Path directory) {
            var url = tag.getAttributeValue("url");
            return url == null ? null : url.replace("$MODULE_DIR$", directory.toString());
        }

        @Override public void disposeModule(Module value) {
            requireOpen();
            var module = owner.requireModule(value);
            if (names.remove(module) == null) throw new IllegalArgumentException("Module is not in this edit");
            groups.remove(module);
        }

        @Override public void renameModule(Module value, String name) throws ModuleWithNameAlreadyExists {
            requireOpen();
            validateName(name);
            var module = member(value);
            var conflict = findModuleByName(name);
            if (conflict != null && conflict != module) throw new ModuleWithNameAlreadyExists(name, "Module already exists: " + name);
            names.put(module, name);
        }

        private static void validateName(String name) {
            if (name == null || name.isBlank() || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0)
                throw new IllegalArgumentException("Expected a module name");
        }

        @Override public Module getModuleToBeRenamed(String newName) {
            var module = findModuleByName(newName);
            return module != null && !module.getName().equals(newName) ? module : null;
        }
        @Override public String getNewName(Module value) {
            var module = member(value);
            var proposed = names.get(module);
            return proposed.equals(module.getName()) ? null : proposed;
        }
        @Override public String getActualName(Module module) { return names.get(member(module)); }
        @Override public boolean hasModuleGroups() { requireOpen(); return !groups.isEmpty(); }
        @Override public String[] getModuleGroupPath(Module value) {
            var path = groups.get(member(value));
            return path == null ? null : path.toArray(String[]::new);
        }
        @Override public void setModuleGroupPath(Module value, String[] path) {
            var module = member(value);
            if (path == null || path.length == 0) groups.remove(module);
            else groups.put(module, List.of(path));
        }

        @Override public boolean isChanged() {
            requireOpen();
            synchronized (owner) {
                if (!List.copyOf(names.keySet()).equals(owner.modules) || !groups.equals(owner.groups)) return true;
                for (var entry : names.entrySet()) if (!entry.getKey().getName().equals(entry.getValue())) return true;
                return false;
            }
        }

        @Override public void commit() {
            requireOpen();
            List<HostedModule> removed;
            boolean changed;
            synchronized (owner) {
                if (revision != owner.getModificationCount()) throw new IllegalStateException("The module model changed during editing");
                changed = isChanged();
                removed = owner.modules.stream().filter(module -> !names.containsKey(module)).toList();
                if (changed) {
                    names.forEach((module, name) -> module.name = name);
                    owner.modules = List.copyOf(names.keySet());
                    owner.groups = Map.copyOf(groups);
                    owner.incModificationCount();
                }
                closed = true;
            }
            removed.forEach(HostedModule::dispose);
            added.stream().filter(module -> !names.containsKey(module)).forEach(HostedModule::dispose);
            if (changed) ProjectRootManager.fireRootsChanged(owner.project);
        }

        @Override public void dispose() {
            if (closed) return;
            closed = true;
            added.forEach(HostedModule::dispose);
        }

        private HostedModule member(Module value) {
            requireOpen();
            var module = owner.requireModule(value);
            if (!names.containsKey(module)) throw new IllegalArgumentException("Module is not in this edit");
            return module;
        }

        private void requireOpen() {
            owner.requireLive();
            if (closed) throw new IllegalStateException("The module edit is closed");
        }
    }
}
