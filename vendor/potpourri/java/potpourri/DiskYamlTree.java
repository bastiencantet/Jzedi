package potpourri;

import com.intellij.openapi.progress.ProgressManager;
import java.io.Reader;
import java.io.StringReader;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Projects the optional YAML runtime's composed nodes onto the host's read-only PSI. */
final class DiskYamlTree {
    private static final int MAX_DEPTH = 32;
    private static final int MAX_NODES = 4096;

    enum Kind { MAPPING, SEQUENCE, PAIR, SCALAR, QUOTED }
    record Node(Kind kind, int start, int end, String text, List<Node> children) {}

    private final int[] offsets;
    private final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());

    private DiskYamlTree(String source) {
        offsets = new int[source.codePointCount(0, source.length()) + 1];
        for (int i = 1; i < offsets.length; i++) {
            offsets[i] = offsets[i - 1] + Character.charCount(source.codePointAt(offsets[i - 1]));
        }
    }

    /** Null leaves a text-only snapshot if a parser is unavailable or the input cannot be represented. */
    static List<Node> read(String source, ClassLoader loader) {
        try {
            Class<?> builder = Class.forName("org.yaml.snakeyaml.Yaml", false, loader);
            Class<?> optionsType = Class.forName("org.yaml.snakeyaml.LoaderOptions", false, loader);
            Class<?> yamlError = Class.forName("org.yaml.snakeyaml.error.YAMLException", false, loader);
            var options = optionsType.getConstructor().newInstance();
            optionsType.getMethod("setNestingDepthLimit", int.class).invoke(options, MAX_DEPTH);
            optionsType.getMethod("setMaxAliasesForCollections", int.class).invoke(options, 0);
            var parser = builder.getConstructor(optionsType).newInstance(options);
            var roots = (Iterable<?>) builder.getMethod("composeAll", Reader.class)
                    .invoke(parser, new StringReader(source));
            var projection = new DiskYamlTree(source);
            var documents = new ArrayList<Node>();
            try {
                for (Object root : roots) documents.add(projection.node(root, 0));
            } catch (RuntimeException failure) {
                if (yamlError.isInstance(failure)) return null;
                throw failure;
            }
            return List.copyOf(documents);
        } catch (InvocationTargetException failure) {
            var cause = failure.getCause();
            if (cause instanceof java.util.concurrent.CancellationException canceled) throw canceled;
            if (cause instanceof VirtualMachineError fatal) throw fatal;
            return null;
        } catch (ReflectiveOperationException | LinkageError | Unrepresentable failure) {
            return null;
        }
    }

    private static Object call(Object object, String method) throws ReflectiveOperationException {
        return object.getClass().getMethod(method).invoke(object);
    }

    private int offset(Object mark) throws ReflectiveOperationException, Unrepresentable {
        if (mark == null) throw new Unrepresentable();
        int index = (Integer) call(mark, "getIndex");
        if (index < 0 || index >= offsets.length) throw new Unrepresentable();
        return offsets[index];
    }

    private Node node(Object object, int depth) throws ReflectiveOperationException, Unrepresentable {
        ProgressManager.checkCanceled();
        // Scalar aliases can share node identity even though collection aliases are disabled.
        if (depth > MAX_DEPTH || seen.size() == MAX_NODES || !seen.add(object)) throw new Unrepresentable();
        int start = offset(call(object, "getStartMark"));
        int end = offset(call(object, "getEndMark"));
        if (end < start) throw new Unrepresentable();
        return switch (((Enum<?>) call(object, "getNodeId")).name()) {
            case "scalar" -> {
                String style = ((Enum<?>) call(object, "getScalarStyle")).name();
                boolean quoted = style.equals("SINGLE_QUOTED") || style.equals("DOUBLE_QUOTED");
                yield new Node(quoted ? Kind.QUOTED : Kind.SCALAR, start, end,
                        (String) call(object, "getValue"), List.of());
            }
            case "sequence", "mapping" -> collection(object, depth, start, end);
            default -> throw new Unrepresentable();
        };
    }

    private Node collection(Object object, int depth, int start, int end)
            throws ReflectiveOperationException, Unrepresentable {
        boolean mapping = ((Enum<?>) call(object, "getNodeId")).name().equals("mapping");
        var children = new ArrayList<Node>();
        for (Object child : (List<?>) call(object, "getValue")) {
            Node value = mapping ? pair(child, depth + 1) : node(child, depth + 1);
            if (value.start() < start || value.end() > end) throw new Unrepresentable();
            children.add(value);
        }
        return new Node(mapping ? Kind.MAPPING : Kind.SEQUENCE, start, end, null, children);
    }

    private Node pair(Object tuple, int depth) throws ReflectiveOperationException, Unrepresentable {
        Node key = node(call(tuple, "getKeyNode"), depth);
        Node value = node(call(tuple, "getValueNode"), depth);
        if (value.start() < key.end()) throw new Unrepresentable();
        return new Node(Kind.PAIR, key.start(), value.end(), null, List.of(key, value));
    }

    private static final class Unrepresentable extends Exception {}
}
