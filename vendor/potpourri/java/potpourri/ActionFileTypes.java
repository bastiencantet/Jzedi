package potpourri;

import com.intellij.openapi.fileTypes.FileType;
import java.lang.reflect.Modifier;
import java.nio.file.Path;

final class ActionFileTypes {
    private static final String PREFIX = "@actionFileType:";

    private ActionFileTypes() {}

    static boolean isBinding(String key) { return key.startsWith(PREFIX); }

    private static boolean asciiSuffixMatches(String name, int start, String suffix) {
        for (int i = 0; i < suffix.length(); i++) {
            char a = name.charAt(start + i), b = suffix.charAt(i);
            if (a >= 'A' && a <= 'Z') a += 'a' - 'A';
            if (b >= 'A' && b <= 'Z') b += 'a' - 'A';
            if (a != b) return false;
        }
        return true;
    }

    static FileType resolve(String path, String[][] bindings, ClassLoader loader) throws ReflectiveOperationException {
        if (path.isEmpty()) return null;
        Path file = Path.of(path).getFileName();
        if (file == null) return null;
        String name = file.toString();
        String selected = null;
        for (var pair : bindings) {
            String key = pair[0];
            if (!isBinding(key)) continue;
            String selector = key.substring(PREFIX.length());
            boolean matches = false;
            if (selector.startsWith("name:")) {
                matches = name.equals(selector.substring(5));
            } else if (selector.startsWith("suffix:")) {
                String suffix = "." + selector.substring(7);
                int start = name.length() - suffix.length();
                matches = start > 0 && asciiSuffixMatches(name, start, suffix);
            }
            if (!matches) continue;
            if (selected != null && !selected.equals(pair[1])) {
                throw new IllegalStateException("Conflicting plugin file type declarations for the selected file");
            }
            selected = pair[1];
        }
        if (selected == null) return null;
        int split = selected.lastIndexOf('#');
        if (split <= 0 || split == selected.length() - 1) throw new IllegalArgumentException("Invalid file type declaration");
        var type = Class.forName(selected.substring(0, split), false, loader).asSubclass(FileType.class);
        var field = type.getField(selected.substring(split + 1));
        if (!Modifier.isStatic(field.getModifiers()) || field.getDeclaringClass() != type ||
                !FileType.class.isAssignableFrom(field.getType())) {
            throw new IllegalArgumentException("Invalid file type singleton declaration");
        }
        return type.cast(java.util.Objects.requireNonNull(field.get(null), "File type singleton is uninitialized"));
    }
}
