package com.intellij.openapi.application;

import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.project.Project;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

final class ProjectComponentSetting<T> {
    private static final String SCHEMA = "potpourri.project.state.schema.";
    static final String WORKSPACE_FILE = "$WORKSPACE_FILE$";
    private static final int MAX_BYTES = 64 * 1024;
    private static final int MAX_ITEMS = 256;
    private final Project project;
    private final PersistentStateComponent<T> component;
    private final Class<?> stateType;
    private final WorkspaceSlot slot;
    private final Path file;
    private final byte[] originalFile;
    private final byte[] initial;
    private final List<Object> pendingSelection = new ArrayList<>();
    private final String[] reconcile;
    private final Field snapshotSelections;
    private final Field snapshotValue;
    private final List<Selection> resolving = new ArrayList<>();
    private boolean reconciliationAbandoned;

    private record Selection(Object identity, java.lang.reflect.Method getter, String wanted) {
        boolean isApplied() throws ReflectiveOperationException {
            return wanted.equals(getter.invoke(identity));
        }
    }

    private record SelectionSnapshot(Field member, IdentityHashMap<Object, String> values) {
        Object value(Field field, Object bean) throws IllegalAccessException {
            return member.equals(field) && values.containsKey(bean) ? values.get(bean) : field.get(bean);
        }
    }

    record WorkspaceSlot(Project project, Path source, Path root, Object fileKey, Path profile, Path file,
            AtomicBoolean retired) {
        boolean isCurrent() {
            if (retired.get()) return false;
            if (!matchesRoot() || !hasPrivateSlotDirectories()) retired.set(true);
            return !retired.get();
        }

        private boolean hasPrivateSlotDirectories() {
            // A no-follow check on the setting itself does not protect the project slot's ancestors.
            try {
                Path directory = profile;
                if (!directoryOrAbsent(directory)) return false;
                for (Path segment : profile.relativize(file.getParent())) {
                    directory = directory.resolve(segment);
                    if (!directoryOrAbsent(directory)) return false;
                }
                return true;
            } catch (SecurityException unavailable) {
                return false;
            }
        }

        private static boolean directoryOrAbsent(Path path) {
            return Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                    || Files.notExists(path, LinkOption.NOFOLLOW_LINKS);
        }

        private boolean matchesRoot() {
            if (fileKey == null) return false;
            try {
                String current = project.getBasePath();
                if (current == null || !source.equals(Path.of(current)) || !source.toRealPath().equals(root)) {
                    return false;
                }
                var attributes = Files.readAttributes(root, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                return attributes.isDirectory() && fileKey.equals(attributes.fileKey());
            } catch (IOException | IllegalArgumentException | SecurityException unavailable) {
                return false;
            }
        }
    }

    static WorkspaceSlot workspaceSlot(Project project, Class<?> service) {
        try {
            State metadata = service.getAnnotation(State.class);
            String profile = System.getProperty("potpourri.component.settings");
            String base = project.getBasePath();
            if (profile == null || base == null || metadata == null || metadata.name().isBlank()
                    || metadata.externalStorageOnly() || metadata.getStateRequiresEdt()
                            && !javax.swing.SwingUtilities.isEventDispatchThread()) return null;
            var active = Arrays.stream(metadata.storages()).filter(storage -> !storage.deprecated())
                    .map(Storage::value).distinct().toList();
            if (!active.equals(List.of(WORKSPACE_FILE))) return null;
            var profilePath = Path.of(profile).normalize();
            var projectPath = Path.of(base);
            if (!profilePath.isAbsolute() || !projectPath.isAbsolute()) return null;
            Path root = projectPath.toRealPath();
            var attributes = Files.readAttributes(root, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isDirectory()) return null;
            String owner = digest(root.toString());
            String key = digest(service.getName() + "\0" + metadata.name());
            return new WorkspaceSlot(project, projectPath, root, attributes.fileKey(), profilePath,
                    profilePath.resolve("workspace-v1").resolve(owner).resolve(key), new AtomicBoolean());
        } catch (Exception | LinkageError failure) {
            System.err.println("Could not locate a plugin workspace settings slot (" + failure.getClass().getSimpleName() + ")");
            return null;
        }
    }

    static <T> ProjectComponentSetting<T> open(Project project, PersistentStateComponent<T> component, WorkspaceSlot slot) {
        if (!Boolean.getBoolean("potpourri.project.state.explicit-schema") || !slot.isCurrent()) return null;
        String expectedStateType = System.getProperty(
                "potpourri.project.state.component." + component.getClass().getName());
        if (expectedStateType == null) return null;
        try {
            T state = component.getState();
            if (state == null || !expectedStateType.equals(state.getClass().getName())) return null;
            return new ProjectComponentSetting<>(project, component, state, slot);
        } catch (Exception | LinkageError failure) {
            System.err.println("Could not restore a persisted plugin workspace component (" + failure.getClass().getSimpleName() + ")");
            return null;
        }
    }

    private ProjectComponentSetting(Project project, PersistentStateComponent<T> component, T state, WorkspaceSlot slot)
            throws ReflectiveOperationException, IOException {
        this.project = project;
        this.component = component;
        this.stateType = state.getClass();
        this.slot = slot;
        this.file = slot.file();
        String plan = System.getProperty("potpourri.project.state.reconcile." + stateType.getName());
        reconcile = plan == null ? null : plan.split(",");
        if (reconcile != null && (reconcile.length != 5 || Arrays.stream(reconcile)
                .anyMatch(name -> !name.matches("[A-Za-z_$][A-Za-z0-9_$]*")))) {
            throw new IOException("Invalid workspace reconciliation schema");
        }
        String snapshot = System.getProperty("potpourri.project.state.snapshot." + stateType.getName());
        if (snapshot == null) {
            snapshotSelections = null;
            snapshotValue = null;
        } else {
            if (reconcile == null) throw new IOException("Workspace snapshot requires a reconciliation schema");
            snapshotSelections = declaredMember(stateType, reconcile[0]).field();
            if (!(snapshotSelections.getGenericType() instanceof ParameterizedType set) || set.getRawType() != Set.class
                    || !(set.getActualTypeArguments()[0] instanceof Class<?> entry)) {
                throw new IOException("Workspace snapshot requires a declared set of selections");
            }
            Member member = declaredMember(entry, snapshot);
            if (member.field().getType() != String.class || !member.policy().isEmpty()) {
                throw new IOException("Workspace snapshot requires a plain string selection");
            }
            snapshotValue = member.field();
        }
        if (!slot.isCurrent()) throw new IOException("Workspace slot changed before reading state");
        originalFile = readFile();
        if (originalFile != null) {
            @SuppressWarnings("unchecked")
            T saved = (T) decode(originalFile);
            if (!slot.isCurrent()) throw new IOException("Workspace project changed while opening state");
            component.loadState(saved);
            if (reconcile != null) {
                var values = declaredMember(stateType, reconcile[0]);
                pendingSelection.addAll((Set<?>) values.field().get(saved));
            }
        }
        initial = encode(component.getState());
    }

    boolean belongsTo(Project owner) {
        return project == owner;
    }

    void reconcile() throws ReflectiveOperationException {
        if (pendingSelection.isEmpty() && resolving.isEmpty()) return;
        if (!slot.isCurrent()) {
            abandonReconciliation();
            return;
        }
        for (var it = resolving.iterator(); it.hasNext();) {
            if (it.next().isApplied()) it.remove();
        }
        if (pendingSelection.isEmpty()) return;
        // The plugin recreates live objects from the active configuration. Restore only a matching selection,
        // through its public operation, once the new model exists.
        var models = (java.util.Collection<?>) component.getClass().getMethod(reconcile[1]).invoke(component);
        for (Object model : List.copyOf(models)) {
            Object identity = model.getClass().getMethod(reconcile[2]).invoke(model);
            int match = pendingSelection.indexOf(identity);
            if (match < 0) continue;
            Object saved = pendingSelection.remove(match);
            var selection = saved.getClass().getMethod(reconcile[3]);
            String wanted = (String) selection.invoke(saved);
            if (wanted != null && !wanted.equals(selection.invoke(identity))) {
                model.getClass().getMethod(reconcile[4], String.class).invoke(model, wanted);
                resolving.add(new Selection(identity, selection, wanted));
            }
        }
    }

    void abandonReconciliation() {
        pendingSelection.clear();
        resolving.clear();
        reconciliationAbandoned = true;
    }

    void save() throws ReflectiveOperationException, IOException {
        if (!slot.isCurrent()) return;
        // A failed restore can leave the live model at its default even after its pending selection was removed.
        if (reconciliationAbandoned) return;
        // Preserve the last clean snapshot if a just-reopened window closes during asynchronous restoration.
        for (var selection : resolving) {
            if (!selection.isApplied()) return;
        }
        T state = component.getState();
        byte[] next = encode(state, snapshotValue == null ? null : snapshot(state));
        if (Arrays.equals(initial, next)) return;
        Path directory = file.getParent();
        if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rwx------")));
        } else {
            Files.createDirectories(directory);
        }
        if (!slot.isCurrent()) return;
        Path lock = file.resolveSibling(file.getFileName() + ".lock");
        try (var channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                     LinkOption.NOFOLLOW_LINKS);
             var acquired = channel.tryLock()) {
            if (acquired == null) throw new IOException("Workspace component is locked");
            if (!slot.isCurrent()) return;
            byte[] current = readFile();
            if (!Arrays.equals(current, originalFile) && !Arrays.equals(current, next))
                throw new IOException("Workspace component changed in another worker");
            Path temporary = Files.createTempFile(directory, "state-", ".tmp");
            try {
                Files.write(temporary, next);
                if (!slot.isCurrent()) return;
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
    }

    private byte[] readFile() throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid workspace state file");
        try (var in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = in.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IOException("Workspace state exceeds limit");
            return bytes;
        }
    }

    private SelectionSnapshot snapshot(T state) throws ReflectiveOperationException, IOException {
        var models = (java.util.Collection<?>) component.getClass().getMethod(reconcile[1]).invoke(component);
        var selections = (Set<?>) snapshotSelections.get(state);
        var values = new IdentityHashMap<Object, String>();
        Class<?> entry = snapshotValue.getDeclaringClass();
        // An imported configuration may replace the stored object while its live model keeps the selection.
        for (Object model : List.copyOf(models)) {
            Object identity = model.getClass().getMethod(reconcile[2]).invoke(model);
            if (identity == null || identity.getClass() != entry) continue;
            for (Object selection : selections) {
                if (selection == null || selection.getClass() != entry || !selection.equals(identity)) continue;
                int pending = pendingSelection.indexOf(selection);
                Object source = pending < 0 ? identity : pendingSelection.get(pending);
                String selected = (String) snapshotValue.get(source);
                if (values.containsKey(selection) && !Objects.equals(values.get(selection), selected)) {
                    throw new IOException("Conflicting live workspace selections");
                }
                values.put(selection, selected);
            }
        }
        return new SelectionSnapshot(snapshotValue, values);
    }

    private byte[] encode(Object value) throws ReflectiveOperationException, IOException {
        return encode(value, null);
    }

    private byte[] encode(Object value, SelectionSnapshot snapshot) throws ReflectiveOperationException, IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            write(out, stateType, value, 0, snapshot);
        }
        if (bytes.size() > MAX_BYTES) throw new IOException("Workspace state exceeds limit");
        return bytes.toByteArray();
    }

    private Object decode(byte[] bytes) throws ReflectiveOperationException, IOException {
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            Object value = read(in, stateType, 0);
            if (in.read() != -1) throw new IOException("Trailing workspace state");
            return value;
        }
    }

    private static void write(DataOutputStream out, Type type, Object value, int depth, SelectionSnapshot snapshot)
            throws ReflectiveOperationException, IOException {
        if (depth > 8 || out.size() > MAX_BYTES) throw new IOException("Workspace state exceeds limit");
        if (type == boolean.class) out.writeBoolean((Boolean) value);
        else if (type == String.class) {
            out.writeBoolean(value != null);
            if (value != null) {
                String text = (String) value;
                if (text.length() > 4096) throw new IOException("Workspace string exceeds limit");
                out.writeUTF(text);
            }
        } else if (type instanceof ParameterizedType set && set.getRawType() == Set.class) {
            Set<?> values = (Set<?>) value;
            if (values.size() > MAX_ITEMS) throw new IOException("Workspace set exceeds limit");
            // Sort the encodings so iteration order alone cannot churn the profile.
            List<byte[]> items = new ArrayList<>();
            int total = 0;
            for (Object item : values) {
                var bytes = new ByteArrayOutputStream();
                write(new DataOutputStream(bytes), set.getActualTypeArguments()[0], item, depth + 1, snapshot);
                byte[] encoded = bytes.toByteArray();
                total += encoded.length;
                if (total + out.size() > MAX_BYTES) throw new IOException("Workspace set exceeds limit");
                items.add(encoded);
            }
            items.sort(Arrays::compareUnsigned);
            out.writeInt(items.size());
            for (byte[] item : items) out.write(item);
        } else if (type instanceof Class<?> bean) {
            for (Member member : fields(bean)) {
                Object fieldValue = snapshot == null ? member.field().get(value) : snapshot.value(member.field(), value);
                member.check(fieldValue);
                write(out, member.field().getGenericType(), fieldValue, depth + 1, snapshot);
            }
        } else throw new IOException("Unsupported workspace state type");
    }

    private static Object read(DataInputStream in, Type type, int depth) throws ReflectiveOperationException, IOException {
        if (depth > 8) throw new IOException("Workspace state exceeds limit");
        if (type == boolean.class) return in.readBoolean();
        if (type == String.class) {
            String value = in.readBoolean() ? in.readUTF() : null;
            if (value != null && value.length() > 4096) throw new IOException("Workspace string exceeds limit");
            return value;
        }
        if (type instanceof ParameterizedType set && set.getRawType() == Set.class) {
            int count = in.readInt();
            if (count < 0 || count > MAX_ITEMS) throw new IOException("Workspace set exceeds limit");
            Set<Object> values = new LinkedHashSet<>();
            for (int i = 0; i < count; i++) values.add(read(in, set.getActualTypeArguments()[0], depth + 1));
            return values;
        }
        if (!(type instanceof Class<?> bean)) throw new IOException("Unsupported workspace state type");
        List<Member> fields = fields(bean);
        Object[] values = new Object[fields.size()];
        for (int i = 0; i < values.length; i++) {
            Member member = fields.get(i);
            values[i] = read(in, member.field().getGenericType(), depth + 1);
            member.check(values[i]);
        }
        Class<?>[] types = fields.stream().map(member -> member.field().getType()).toArray(Class<?>[]::new);
        java.lang.reflect.Constructor<?> constructor;
        try {
            constructor = bean.getConstructor(types);
        } catch (NoSuchMethodException absent) {
            return restoreMutableBean(bean, fields, values);
        }
        return constructor.newInstance(values);
    }

    private static Object restoreMutableBean(Class<?> bean, List<Member> fields, Object[] values)
            throws ReflectiveOperationException, IOException {
        // This is a separate opt-in within the existing explicit workspace schema.
        String approval = "-D" + SCHEMA + bean.getName() + ".bean=";
        boolean enabled = ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(argument -> argument.startsWith(approval)).reduce((first, last) -> last)
                .filter(argument -> argument.equals(approval + "true")).isPresent();
        if (!enabled) throw new IOException("Workspace bean restoration is not enabled");
        List<Method> setters = new ArrayList<>();
        for (Member member : fields) {
            Field field = member.field();
            Class<?> type = field.getType();
            if ((type != String.class && type != boolean.class) || Modifier.isFinal(field.getModifiers())) {
                throw new IOException("Invalid mutable workspace field");
            }
            String name = field.getName();
            Method setter = bean.getMethod("set" + Character.toUpperCase(name.charAt(0)) + name.substring(1), type);
            if (setter.getReturnType() != void.class || Modifier.isStatic(setter.getModifiers())) {
                throw new IOException("Invalid mutable workspace setter");
            }
            setters.add(setter);
        }
        Object restored = bean.getConstructor().newInstance();
        for (int i = 0; i < values.length; i++) setters.get(i).invoke(restored, values[i]);
        return restored;
    }

    private record Member(Field field, String policy) {
        void check(Object value) throws IOException {
            if (policy.isEmpty() || value == null) return;
            if (policy.equals("local-path")) {
                ScalarComponentSetting.checkLocalPath((String) value);
                return;
            }
            try {
                String text = (String) value;
                // VFS file URLs keep literal spaces. Escape them only for validation; the saved
                // string must still match the value provided by the live workspace service.
                boolean localPolicy = policy.equals("local-url");
                var uri = java.net.URI.create(localPolicy ? text.replace(" ", "%20") : text);
                boolean local = "file".equals(uri.getScheme()) && uri.getRawAuthority() == null
                        && uri.getPath() != null && uri.getPath().startsWith("/");
                boolean serverPath = !uri.isAbsolute() && uri.getRawAuthority() == null;
                if (uri.getRawQuery() != null || uri.getRawFragment() != null
                        || !(localPolicy && local || policy.equals("server-path") && serverPath))
                    throw new IOException("Invalid workspace reference");
            } catch (IllegalArgumentException failure) {
                throw new IOException("Invalid workspace reference");
            }
        }
    }

    private static Member declaredMember(Class<?> type, String name) throws ReflectiveOperationException, IOException {
        return fields(type).stream().filter(member -> member.field().getName().equals(name))
                .findFirst().orElseThrow(() -> new IOException("Workspace projection requires a stored field"));
    }

    private static List<Member> fields(Class<?> type) throws ReflectiveOperationException, IOException {
        String schema = System.getProperty(SCHEMA + type.getName());
        if (schema == null || schema.isBlank() || type.isAnnotationPresent(com.intellij.util.xmlb.annotations.Transient.class))
            throw new IOException("Workspace type is not enabled");
        List<Member> result = new ArrayList<>();
        for (String entry : schema.split(",")) {
            String[] parts = entry.split(":", 2);
            Field field = type.getDeclaredField(parts[0]);
            String policy = parts.length == 1 ? "" : parts[1];
            if (!policy.isEmpty() && (field.getType() != String.class
                    || !Set.of("local-url", "server-path", "local-path").contains(policy))) {
                throw new IOException("Invalid workspace field policy");
            }
            int modifiers = field.getModifiers();
            if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers) || field.isSynthetic()
                    || field.isAnnotationPresent(com.intellij.util.xmlb.annotations.Transient.class)
                    || !field.trySetAccessible()) throw new IOException("Invalid workspace state schema");
            result.add(new Member(field, policy));
        }
        return result;
    }

    private static String digest(String value) throws java.security.NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
