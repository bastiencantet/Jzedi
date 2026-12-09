package com.intellij.openapi.util.text;

import java.util.Comparator;

public final class NaturalComparator {
    private NaturalComparator() {}
    public static final Comparator<String> INSTANCE = NaturalComparator::compare;

    public static int compare(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            char x = a.charAt(i), y = b.charAt(j);
            if (Character.isDigit(x) && Character.isDigit(y)) {
                int left = i, right = j;
                while (i < a.length() && Character.isDigit(a.charAt(i))) i++;
                while (j < b.length() && Character.isDigit(b.charAt(j))) j++;
                while (left < i && a.charAt(left) == '0') left++;
                while (right < j && b.charAt(right) == '0') right++;
                int order = Integer.compare(i - left, j - right);
                if (order == 0) order = a.substring(left, i).compareTo(b.substring(right, j));
                if (order != 0) return order;
            } else {
                int order = Character.compare(Character.toLowerCase(x), Character.toLowerCase(y));
                if (order != 0) return order;
                i++;
                j++;
            }
        }
        int order = Integer.compare(a.length() - i, b.length() - j);
        return order == 0 ? a.compareTo(b) : order;
    }
}
