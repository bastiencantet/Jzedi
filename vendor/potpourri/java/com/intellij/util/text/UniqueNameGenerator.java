package com.intellij.util.text;

import com.intellij.openapi.util.Condition;
import com.intellij.util.Function;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

public class UniqueNameGenerator implements Condition<String> {
    private final Set<String> names = new HashSet<>();

    public UniqueNameGenerator() {}

    public <T> UniqueNameGenerator(Collection<? extends T> existing, Function<? super T, String> name) {
        for (T item : existing) {
            addExistingName(name == null ? item.toString() : Objects.toString(name.fun(item), ""));
        }
    }

    @Override public final boolean value(String name) { return isUnique(name); }
    public final boolean isUnique(String name) { return !names.contains(Objects.requireNonNull(name)); }
    public final boolean isUnique(String base, String prefix, String suffix) {
        return isUnique(prefix + base + suffix);
    }
    public void addExistingName(String name) { names.add(Objects.requireNonNull(name)); }

    public String generateUniqueName(String base) {
        return generateUniqueName(base, "", "");
    }

    public String generateUniqueName(String base, String prefix, String suffix) {
        return generateUniqueName(base, prefix, suffix, "", "");
    }

    public String generateUniqueName(String base, String prefix, String suffix, String before, String after) {
        String result = generateUniqueName(base, prefix, suffix, before, after, this);
        addExistingName(result);
        return result;
    }

    public static String generateUniqueName(String base, Collection<String> used) {
        return generateUniqueName(base, "", "", used);
    }

    public static String generateUniqueName(String base, String prefix, String suffix, Collection<String> used) {
        return generateUniqueName(base, prefix, suffix, candidate -> !used.contains(candidate));
    }

    public static String generateUniqueName(String base, Condition<? super String> available) {
        return generateUniqueName(base, "", "", available);
    }

    public static String generateUniqueNameOneBased(String base, Condition<? super String> available) {
        return generate(base, "", "", "", "", available, 1);
    }

    public static String generateUniqueName(String base, String prefix, String suffix,
                                            Condition<? super String> available) {
        return generateUniqueName(base, prefix, suffix, "", "", available);
    }

    public static String generateUniqueName(String base, String prefix, String suffix, String before,
                                            String after, Condition<? super String> available) {
        return generate(base, prefix, suffix, before, after, available, 2);
    }

    private static String generate(String base, String prefix, String suffix, String before, String after,
                                   Condition<? super String> available, int start) {
        String first = (prefix + base + suffix).trim();
        if (available.value(first)) return first;
        var numbered = Pattern.compile("(.+?)" + Pattern.quote(before) + "([0-9]{1,9})").matcher(base);
        if (numbered.matches()) {
            base = numbered.group(1);
            start = Integer.parseInt(numbered.group(2)) + 1;
        }
        for (int i = start; i > 0; i++) {
            String candidate = (prefix + base + before + i + after + suffix).trim();
            if (available.value(candidate)) return candidate;
        }
        throw new IllegalStateException("No available name for " + base);
    }
}
