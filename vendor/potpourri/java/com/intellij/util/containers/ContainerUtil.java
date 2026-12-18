package com.intellij.util.containers;

import com.intellij.openapi.util.Condition;
import com.intellij.openapi.util.Pair;
import com.intellij.util.ArrayUtil;
import com.intellij.util.Function;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public final class ContainerUtil {
    private ContainerUtil() {}

    private static final class ConcurrentArrayList<E> extends CopyOnWriteArrayList<E>
        implements ConcurrentList<E> {}

    public static <T extends Comparable<? super T>> List<T> sorted(Collection<? extends T> values) {
        var copy = new ArrayList<T>(values);
        copy.sort(null);
        return java.util.Collections.unmodifiableList(copy);
    }

    @SafeVarargs
    public static <T> List<T> concat(List<? extends T>... lists) {
        requireArgument(lists, "lists");
        return concatenatedView(Arrays.asList(lists));
    }

    public static <T> List<T> concat(List<List<? extends T>> lists) {
        requireArgument(lists, "lists");
        return concatenatedView(new ArrayList<>(lists));
    }

    public static <T> List<T> concat(List<? extends T> first, List<? extends T> second) {
        requireArgument(first, "first");
        requireArgument(second, "second");
        if (first.isEmpty()) return second.isEmpty() ? List.of() : originalList(second);
        if (second.isEmpty()) return originalList(first);
        int boundary = first.size();
        int size = boundary + second.size();
        return new AbstractList<>() {
            @Override public T get(int index) {
                Objects.checkIndex(index, size);
                return index < boundary ? first.get(index) : second.get(index - boundary);
            }

            @Override public int size() { return size; }
        };
    }

    public static <T> List<T> concat(Iterable<? extends Collection<? extends T>> collections) {
        requireArgument(collections, "collections");
        var result = new ArrayList<T>();
        for (var collection : collections) result.addAll(collection);
        return result.isEmpty() ? List.of() : Collections.unmodifiableList(result);
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> originalList(List<? extends T> list) { return (List<T>) list; }

    private static <T> List<T> concatenatedView(List<? extends List<? extends T>> lists) {
        if (lists.size() == 1) {
            var only = lists.get(0);
            if (only == null) throw new IllegalStateException("The concatenated list is null");
            return originalList(only);
        }
        int size = lists.stream().mapToInt(List::size).sum();
        if (size == 0) return List.of();
        return new AbstractList<>() {
            @Override public T get(int index) {
                Objects.checkIndex(index, size);
                for (var list : lists) {
                    if (index < list.size()) return list.get(index);
                    index -= list.size();
                }
                throw new IndexOutOfBoundsException("Concatenated lists changed size");
            }

            @Override public int size() { return size; }
        };
    }

    public static <T> List<T> filter(T[] values, Condition<? super T> condition) {
        requireArgument(values, "values");
        return filter(Arrays.asList(values), condition);
    }

    public static <T> List<T> filter(Collection<? extends T> values, Condition<? super T> condition) {
        requireArgument(values, "values");
        requireArgument(condition, "condition");
        var result = new ArrayList<T>();
        for (T value : values) {
            if (condition.value(value)) result.add(value);
        }
        return result.isEmpty() ? List.of() : Collections.unmodifiableList(result);
    }

    public static <T> boolean exists(T[] values, Condition<? super T> condition) {
        requireArgument(values, "values");
        return exists(Arrays.asList(values), condition);
    }

    public static <T> boolean exists(Iterable<? extends T> values, Condition<? super T> condition) {
        requireArgument(values, "values");
        requireArgument(condition, "condition");
        for (T value : values) {
            if (condition.value(value)) return true;
        }
        return false;
    }

    public static <T> List<T> emptyList() {
        return Collections.emptyList();
    }

    public static <T> List<T> createMaybeSingletonList(T element) {
        return element == null ? emptyList() : Collections.singletonList(element);
    }

    public static <T> Set<T> createMaybeSingletonSet(T element) {
        return element == null ? Collections.emptySet() : Collections.singleton(element);
    }

    public static boolean isEmpty(Collection<?> values) {
        return values == null || values.isEmpty();
    }

    public static boolean isEmpty(Map<?, ?> values) {
        return values == null || values.isEmpty();
    }

    public static <T> void addIfNotNull(Collection<? super T> values, T value) {
        if (value != null) values.add(value);
    }

    @SafeVarargs
    public static <T, C extends Collection<? super T>> C addAll(C values, T... additions) {
        for (T value : additions) values.add(value);
        return values;
    }

    public static <T> void addAll(Collection<? super T> values, Iterable<? extends T> additions) {
        addAll(values, additions.iterator());
    }

    public static <T> void addAll(Collection<? super T> values, Iterator<? extends T> additions) {
        additions.forEachRemaining(values::add);
    }

    @SafeVarargs
    public static <T> ArrayList<T> newArrayList(T... values) {
        return new ArrayList<>(Arrays.asList(values));
    }

    public static <T> ArrayList<T> newArrayList(Iterable<? extends T> values) {
        var result = new ArrayList<T>();
        addAll(result, values);
        return result;
    }

    @SafeVarargs
    public static <T> HashSet<T> newHashSet(T... values) {
        return new HashSet<>(Arrays.asList(values));
    }

    public static <T> HashSet<T> newHashSet(Iterator<? extends T> values) {
        var result = new HashSet<T>();
        addAll(result, values);
        return result;
    }

    public static <T> LinkedHashSet<T> newLinkedHashSet(Iterable<? extends T> values) {
        var result = new LinkedHashSet<T>();
        addAll(result, values);
        return result;
    }

    public static <T> Set<T> newConcurrentSet() {
        return ConcurrentHashMap.newKeySet();
    }

    public static <T> T find(T[] values, Condition<? super T> condition) {
        return find(Arrays.asList(values), condition);
    }

    public static <T> T find(Iterable<? extends T> values, Condition<? super T> condition) {
        requireArgument(condition, "condition");
        for (T value : values) {
            if (condition.value(value)) return value;
        }
        return null;
    }

    public static <T> T find(Iterable<? extends T> values, T equalTo) {
        requireArgument(equalTo, "equalTo");
        return find(values, (Condition<T>) value -> equalTo == value || equalTo.equals(value));
    }

    public static <T, U extends T> U findInstance(T[] values, Class<? extends U> type) {
        return findInstance(Arrays.asList(values), type);
    }

    public static <T, U extends T> U findInstance(Iterable<? extends T> values, Class<? extends U> type) {
        requireArgument(type, "type");
        return type.cast(find(values, (Condition<T>) type::isInstance));
    }

    public static <T> List<T> findAll(Collection<? extends T> values, Condition<? super T> condition) {
        return filter(values, condition);
    }

    public static <T> List<T> findAll(T[] values, Condition<? super T> condition) {
        return filter(values, condition);
    }

    public static <T, U extends T> List<U> findAll(T[] values, Class<U> type) {
        return filterIsInstance(values, type);
    }

    public static <T, U extends T> List<U> findAll(Collection<? extends T> values, Class<U> type) {
        return filterIsInstance(values, type);
    }

    public static <T> List<T> filterIsInstance(Object[] values, Class<? extends T> type) {
        return filterIsInstance(Arrays.asList(values), type);
    }

    public static <T> List<T> filterIsInstance(Collection<?> values, Class<? extends T> type) {
        requireArgument(type, "type");
        var result = new ArrayList<T>();
        for (Object value : values) {
            if (type.isInstance(value)) result.add(type.cast(value));
        }
        return Collections.unmodifiableList(result);
    }

    public static <T> boolean and(T[] values, Condition<? super T> condition) {
        return and(Arrays.asList(values), condition);
    }

    public static <T> boolean and(Iterable<? extends T> values, Condition<? super T> condition) {
        requireArgument(condition, "condition");
        return !exists(values, value -> !condition.value(value));
    }

    public static <T> boolean all(Collection<? extends T> values, Condition<? super T> condition) {
        return and(values, condition);
    }

    public static <T> boolean or(T[] values, Condition<? super T> condition) {
        return exists(values, condition);
    }

    public static <T> boolean or(Iterable<? extends T> values, Condition<? super T> condition) {
        return exists(values, condition);
    }

    public static <T, R> List<R> map(T[] values, Function<? super T, ? extends R> transform) {
        return map(Arrays.asList(values).iterator(), transform);
    }

    public static <T, R> List<R> map(Iterable<? extends T> values, Function<? super T, ? extends R> transform) {
        return map(values.iterator(), transform);
    }

    public static <T, R> List<R> map(Iterator<? extends T> values, Function<? super T, ? extends R> transform) {
        requireArgument(transform, "transform");
        var result = new ArrayList<R>();
        values.forEachRemaining(value -> result.add(transform.fun(value)));
        return Collections.unmodifiableList(result);
    }

    public static <T, R> R[] map(T[] values, Function<? super T, ? extends R> transform, R[] target) {
        requireArgument(transform, "transform");
        R[] result = target.length < values.length ? Arrays.copyOf(target, values.length) : target;
        for (int i = 0; i < values.length; i++) result[i] = transform.fun(values[i]);
        return result;
    }

    public static <T, R> List<R> mapNotNull(T[] values, Function<? super T, ? extends R> transform) {
        return mapNotNull(Arrays.asList(values), transform);
    }

    public static <T, R> List<R> mapNotNull(Iterable<? extends T> values, Function<? super T, ? extends R> transform) {
        requireArgument(transform, "transform");
        var result = new ArrayList<R>();
        for (T value : values) addIfNotNull(result, transform.fun(value));
        return Collections.unmodifiableList(result);
    }

    public static <T, R> R[] mapNotNull(T[] values, Function<? super T, ? extends R> transform, R[] target) {
        assert target.length == 0 : "Expected an empty output array";
        return mapNotNull(values, transform).toArray(target);
    }

    public static <T> Object[] map2Array(T[] values, Function<? super T, Object> transform) {
        return map2Array(values, Object.class, transform);
    }

    public static <T> Object[] map2Array(Collection<? extends T> values, Function<? super T, Object> transform) {
        return map2Array(values, Object.class, transform);
    }

    public static <T, R> R[] map2Array(T[] values, Class<R> type, Function<? super T, ? extends R> transform) {
        return map2Array(Arrays.asList(values), type, transform);
    }

    public static <T, R> R[] map2Array(Collection<? extends T> values, Class<R> type, Function<? super T, ? extends R> transform) {
        requireArgument(transform, "transform");
        R[] result = ArrayUtil.newArray(type, values.size());
        int index = 0;
        for (T value : values) result[index++] = transform.fun(value);
        return result;
    }

    public static <T, R> R[] map2Array(Collection<? extends T> values, R[] target, Function<? super T, ? extends R> transform) {
        return map(values, transform).toArray(target);
    }

    public static <T, R> R[] map2Array(T[] values, R[] target, Function<? super T, ? extends R> transform) {
        return map(values, transform).toArray(target);
    }

    public static <T, R> Set<R> map2Set(T[] values, Function<? super T, ? extends R> transform) {
        return map2Set(Arrays.asList(values), transform);
    }

    public static <T, R> Set<R> map2Set(Collection<? extends T> values, Function<? super T, ? extends R> transform) {
        return mapSet(values, transform, false);
    }

    public static <T, R> Set<R> map2SetNotNull(Collection<? extends T> values, Function<? super T, ? extends R> transform) {
        return mapSet(values, transform, true);
    }

    private static <T, R> Set<R> mapSet(Collection<? extends T> values, Function<? super T, ? extends R> transform,
                                       boolean skipNull) {
        requireArgument(transform, "transform");
        var result = new HashSet<R>();
        for (T value : values) {
            R mapped = transform.fun(value);
            if (!skipNull || mapped != null) result.add(mapped);
        }
        return Collections.unmodifiableSet(result);
    }

    public static <T, K, V> Map<K, V> map2Map(Collection<? extends T> values,
                                             Function<? super T, ? extends Pair<? extends K, ? extends V>> transform) {
        return mapPairs(values, transform, false);
    }

    public static <T, K, V> Map<K, V> map2MapNotNull(Collection<? extends T> values,
                                                    Function<? super T, ? extends Pair<? extends K, ? extends V>> transform) {
        return mapPairs(values, transform, true);
    }

    private static <T, K, V> Map<K, V> mapPairs(Collection<? extends T> values,
                                                Function<? super T, ? extends Pair<? extends K, ? extends V>> transform,
                                                boolean skipNull) {
        requireArgument(transform, "transform");
        var result = new HashMap<K, V>();
        for (T value : values) {
            var pair = transform.fun(value);
            if (!skipNull || pair != null) result.put(pair.first, pair.second);
        }
        return Collections.unmodifiableMap(result);
    }

    public static <T> List<T> sorted(Collection<? extends T> values, Comparator<? super T> comparator) {
        requireArgument(comparator, "comparator");
        var copy = new ArrayList<T>(values);
        copy.sort(comparator);
        return Collections.unmodifiableList(copy);
    }

    public static <T> List<T> reverse(List<? extends T> values) {
        if (values.isEmpty()) return emptyList();
        return new AbstractList<>() {
            @Override public T get(int index) { return values.get(values.size() - 1 - index); }
            @Override public int size() { return values.size(); }
        };
    }

    public static <T> T getFirstItem(Collection<? extends T> values, T defaultValue) {
        return isEmpty(values) ? defaultValue : values.iterator().next();
    }

    public static <T> T getLastItem(List<? extends T> values) {
        return getLastItem(values, null);
    }

    public static <T> T getLastItem(List<? extends T> values, T defaultValue) {
        return isEmpty(values) ? defaultValue : values.get(values.size() - 1);
    }

    public static <T> T getOnlyItem(Collection<? extends T> values) {
        return getOnlyItem(values, null);
    }

    public static <T> T getOnlyItem(Collection<? extends T> values, T defaultValue) {
        return values == null || values.size() != 1 ? defaultValue : values.iterator().next();
    }

    public static <T> List<T> getFirstItems(List<T> values, int count) {
        if (count < 0) throw new IllegalArgumentException("Expected a non-negative item count");
        return count >= values.size() ? values : values.subList(0, count);
    }

    public static <T> List<T> subList(List<T> values, int start) {
        return values.subList(start, values.size());
    }

    public static <T> Set<T> union(Set<? extends T> first, Set<? extends T> second) {
        return union((Collection<? extends T>) first, second);
    }

    public static <T> Set<T> union(Collection<? extends T> first, Collection<? extends T> second) {
        var result = new HashSet<T>(first);
        result.addAll(second);
        return Collections.unmodifiableSet(result);
    }

    public static <T> Collection<T> intersection(Collection<? extends T> first, Collection<? extends T> second) {
        return filter(first, second::contains);
    }

    public static <T> Collection<T> subtract(Collection<? extends T> first, Collection<? extends T> second) {
        var result = new HashSet<T>(first);
        result.removeAll(second);
        return result.isEmpty() ? emptyList() : Collections.unmodifiableCollection(result);
    }

    public static <T> int indexOf(List<? extends T> values, Condition<? super T> condition) {
        requireArgument(condition, "condition");
        int index = 0;
        for (T value : values) {
            if (condition.value(value)) return index;
            index++;
        }
        return -1;
    }

    public static <T> int indexOf(T[] values, Condition<? super T> condition) {
        return indexOf(Arrays.asList(values), condition);
    }

    public static <T> Iterable<T> concat(Iterable<? extends T> first, Iterable<? extends T> second) {
        requireArgument(first, "first");
        requireArgument(second, "second");
        return () -> new Iterator<>() {
            private Iterator<? extends T> current = first.iterator();
            private boolean onSecond;

            @Override public boolean hasNext() {
                if (!onSecond && !current.hasNext()) {
                    current = second.iterator();
                    onSecond = true;
                }
                return current.hasNext();
            }

            @Override public T next() {
                if (!hasNext()) throw new NoSuchElementException();
                return current.next();
            }
        };
    }

    public static <T> List<T> flatten(Iterable<? extends Collection<? extends T>> values) {
        return concat(values);
    }

    public static <T, R> List<R> flatMap(Iterable<? extends T> values, Function<? super T, ? extends List<? extends R>> transform) {
        requireArgument(transform, "transform");
        List<? extends R> first = null;
        ArrayList<R> merged = null;
        for (T value : values) {
            var mapped = transform.fun(value);
            if (mapped.isEmpty()) continue;
            if (first == null) {
                first = mapped;
            } else {
                if (merged == null) merged = new ArrayList<>(first);
                merged.addAll(mapped);
            }
        }
        if (merged != null) return Collections.unmodifiableList(merged);
        return first == null ? emptyList() : Collections.unmodifiableList(first);
    }

    private static void requireArgument(Object value, String name) {
        if (value == null) throw new IllegalArgumentException(name + " must not be null");
    }

    public static <T, R> List<R> map(Collection<? extends T> values, Function<? super T, ? extends R> transform) {
        var result = new ArrayList<R>(values.size());
        for (T value : values) result.add(transform.fun(value));
        return result;
    }

    @SafeVarargs
    public static <T> List<T> append(List<? extends T> values, T... appended) {
        Objects.requireNonNull(values);
        Objects.requireNonNull(appended);
        // The SDK exposes the original list when there is nothing to append.
        if (appended.length == 0) {
            @SuppressWarnings("unchecked")
            List<T> original = (List<T>) values;
            return original;
        }
        return new AbstractList<>() {
            @Override public T get(int index) {
                int prefix = values.size();
                return index < prefix ? values.get(index) : appended[index - prefix];
            }

            @Override public int size() { return values.size() + appended.length; }
        };
    }

    public static <T, R> List<R> mapNotNull(Collection<? extends T> values,
                                             Function<? super T, ? extends R> transform) {
        Objects.requireNonNull(transform);
        var result = new ArrayList<R>(values.size());
        for (T value : values) {
            R mapped = transform.fun(value);
            if (mapped != null) result.add(mapped);
        }
        return result.isEmpty() ? List.of() : Collections.unmodifiableList(result);
    }

    public static <T> T getFirstItem(List<? extends T> values) {
        return values == null || values.isEmpty() ? null : values.get(0);
    }

    public static <T> T getFirstItem(Collection<? extends T> values) {
        return values == null || values.isEmpty() ? null : values.iterator().next();
    }

    public static <T> List<T> notNullize(List<T> values) {
        return values == null ? Collections.emptyList() : values;
    }

    public static <K, V> Map<K, V> notNullize(Map<K, V> values) {
        return values == null ? Collections.emptyMap() : values;
    }

    public static <K, V> java.util.concurrent.ConcurrentMap<K, V> createConcurrentSoftValueMap() {
        return new ConcurrentSoftValueMap<>();
    }

    public static <E> List<E> createLockFreeCopyOnWriteList() { return new CopyOnWriteArrayList<>(); }

    public static <E> ConcurrentList<E> createConcurrentList() { return new ConcurrentArrayList<>(); }
}
