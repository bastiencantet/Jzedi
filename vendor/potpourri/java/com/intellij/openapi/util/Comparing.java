package com.intellij.openapi.util;

import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Objects;

public final class Comparing {
    private Comparing() {}

    public static <T> boolean equal(T left, T right) {
        if (left instanceof Object[] a && right instanceof Object[] b) return Arrays.equals(a, b);
        if (left instanceof CharSequence a && right instanceof CharSequence b) return equal(a, b);
        return Objects.equals(left, right);
    }
    public static boolean equal(CharSequence left, CharSequence right) { return equal(left, right, true); }
    public static boolean equal(CharSequence left, CharSequence right, boolean sensitive) {
        if (left == right) return true;
        if (left == null || right == null || left.length() != right.length()) return false;
        return sensitive ? CharSequence.compare(left, right) == 0 : left.toString().equalsIgnoreCase(right.toString());
    }
    public static boolean equal(String left, String right) { return Objects.equals(left, right); }
    public static boolean equal(String left, String right, boolean sensitive) {
        return sensitive ? equal(left, right) : left == null ? right == null : left.equalsIgnoreCase(right);
    }
    public static boolean strEqual(String left, String right) { return strEqual(left, right, true); }
    public static boolean strEqual(String left, String right, boolean sensitive) {
        return equal(left == null ? "" : left, right == null ? "" : right, sensitive);
    }
    public static <T> boolean haveEqualElements(Collection<? extends T> left, Collection<? extends T> right) {
        return left.size() == right.size() && new HashSet<>(left).equals(new HashSet<>(right));
    }
    public static <T> boolean haveEqualElements(T[] left, T[] right) {
        return left == right || left != null && right != null && haveEqualElements(Arrays.asList(left), Arrays.asList(right));
    }
    public static int hashcode(Object value) { return Objects.hashCode(value); }
    public static int hashcode(Object left, Object right) { return hashcode(left) ^ hashcode(right); }
    public static int unorderedHashcode(Collection<?> values) {
        int result = 0;
        for (Object value : values) result += hashcode(value);
        return result;
    }
    public static int compare(boolean left, boolean right) { return Boolean.compare(left, right); }
    public static int compare(int left, int right) { return Integer.compare(left, right); }
    public static int compare(byte[] left, byte[] right) {
        if (left == right) return 0;
        if (left == null) return 1;
        if (right == null) return -1;
        int length = Integer.compare(left.length, right.length);
        return length == 0 ? Integer.signum(Arrays.compare(left, right)) : length;
    }
    public static <T extends Comparable<? super T>> int compare(T left, T right) {
        return compare(left, right, Comparator.naturalOrder());
    }
    public static <T> int compare(T left, T right, Comparator<? super T> comparator) {
        if (left == right) return 0;
        if (left == null) return -1;
        if (right == null) return 1;
        return comparator.compare(left, right);
    }
}
