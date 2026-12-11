package com.intellij.openapi.roots.libraries;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootEvent;
import com.intellij.openapi.roots.ModuleRootListener;
import com.intellij.openapi.roots.OrderRootType;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class LibraryTablesRegistrar {
    public static final String PROJECT_LEVEL = "project";
    public static final String APPLICATION_LEVEL = "application";

    private final Table application = new Table(APPLICATION_LEVEL, null);

    public static LibraryTablesRegistrar getInstance() {
        return ApplicationManager.getApplication().getService(LibraryTablesRegistrar.class);
    }

    public LibraryTable getLibraryTable() { return application; }

    public LibraryTable getLibraryTable(Project project) {
        return project.getService(ProjectLibraries.class).table;
    }

    public long getModificationCount(Project project) {
        return project.getService(ProjectLibraries.class).table.getModificationCount();
    }

    public static final class ProjectLibraries {
        private final Table table;
        private ProjectLibraries(Project project) { table = new Table(PROJECT_LEVEL, project); }
    }

    private static final class Table implements LibraryTable {
        private final String level;
        private final Project project;
        private final Map<String, Entry> entries = new LinkedHashMap<>();
        private long changes;

        Table(String level, Project project) { this.level = level; this.project = project; }

        @Override public String getTableLevel() { return level; }

        @Override public synchronized Library[] getLibraries() {
            return entries.values().toArray(Library[]::new);
        }

        @Override public synchronized Library getLibraryByName(String name) { return entries.get(name); }

        @Override public Library createLibrary(String name) {
            Objects.requireNonNull(name);
            var entry = new Entry(this, name);
            synchronized (this) {
                if (entries.containsKey(name)) throw new IllegalArgumentException("Library already exists: " + name);
                entries.put(name, entry);
                changes++;
            }
            rootsChanged();
            return entry;
        }

        @Override public void removeLibrary(Library library) {
            if (library == null) return;
            synchronized (this) {
                if (!entries.remove(library.getName(), library)) return;
                changes++;
            }
            rootsChanged();
        }

        void rootsChanged() {
            if (project != null && !project.isDisposed())
                project.getMessageBus().syncPublisher(ModuleRootListener.TOPIC).rootsChanged(new ModuleRootEvent(project));
        }

        synchronized long getModificationCount() { return changes; }
    }

    private static final class Entry implements Library {
        private final Table owner;
        private final String name;
        private Map<OrderRootType, List<String>> roots = Map.of();
        private long revision;

        Entry(Table owner, String name) {
            this.owner = owner;
            this.name = name;
        }

        @Override public String getName() { return name; }

        @Override public String[] getUrls(OrderRootType type) {
            synchronized (owner) {
                return roots.getOrDefault(type, List.of()).toArray(String[]::new);
            }
        }

        @Override public VirtualFile[] getFiles(OrderRootType type) {
            var files = new ArrayList<VirtualFile>();
            var manager = VirtualFileManager.getInstance();
            for (String root : getUrls(type)) {
                var file = manager.findFileByUrl(root);
                if (file != null) files.add(file);
            }
            return files.toArray(VirtualFile[]::new);
        }

        @Override public ModifiableModel getModifiableModel() {
            synchronized (owner) {
                return new Edit(this);
            }
        }
    }

    private static final class Edit implements Library.ModifiableModel {
        private final Entry entry;
        private final long revision;
        private final Map<OrderRootType, List<String>> roots = new LinkedHashMap<>();
        private boolean closed;

        Edit(Entry entry) {
            this.entry = entry;
            revision = entry.revision;
            entry.roots.forEach((type, urls) -> roots.put(type, new ArrayList<>(urls)));
        }

        @Override public void addRoot(String url, OrderRootType type) {
            requireOpen();
            Objects.requireNonNull(url);
            var urls = roots.computeIfAbsent(Objects.requireNonNull(type), ignored -> new ArrayList<>());
            if (!urls.contains(url)) urls.add(url);
        }

        @Override public void addRoot(VirtualFile file, OrderRootType type) {
            addRoot(file.getUrl(), type);
        }

        @Override public boolean removeRoot(String url, OrderRootType type) {
            requireOpen();
            var urls = roots.get(type);
            if (urls == null || !urls.remove(url)) return false;
            if (urls.isEmpty()) roots.remove(type);
            return true;
        }

        @Override public void commit() {
            requireOpen();
            var table = entry.owner;
            boolean changed;
            synchronized (table) {
                if (table.entries.get(entry.name) != entry || revision != entry.revision)
                    throw new IllegalStateException("The library changed while it was being edited");
                changed = !entry.roots.equals(roots);
                if (changed) {
                    var updated = new LinkedHashMap<OrderRootType, List<String>>();
                    roots.forEach((type, urls) -> updated.put(type, List.copyOf(urls)));
                    entry.roots = Map.copyOf(updated);
                    entry.revision++;
                    table.changes++;
                }
                closed = true;
            }
            if (changed) table.rootsChanged();
        }

        @Override public void dispose() { closed = true; }

        private void requireOpen() {
            if (closed) throw new IllegalStateException("The library edit is closed");
        }
    }
}
