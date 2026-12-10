package com.intellij.ide.util.treeView;

import java.util.Comparator;

public final class FileNameComparator {
    private static final Comparator<String> INSTANCE = FileNameComparator::compare;

    private FileNameComparator() {}
    public static Comparator<String> getInstance() { return INSTANCE; }

    private static boolean digit(char value) { return value >= '0' && value <= '9'; }

    private static int digitEnd(String value, int start) {
        int end = start;
        while (end < value.length() && digit(value.charAt(end))) end++;
        return end;
    }

    private static int significantStart(String value, int start, int end) {
        while (start < end && value.charAt(start) == '0') start++;
        return start;
    }

    private static int compare(String left, String right) {
        int a = 0, b = 0;
        while (a < left.length() && b < right.length()) {
            char x = left.charAt(a), y = right.charAt(b);
            if (digit(x) && digit(y)) {
                int nextA = digitEnd(left, a), nextB = digitEnd(right, b);
                a = significantStart(left, a, nextA);
                b = significantStart(right, b, nextB);
                int length = Integer.compare(nextA - a, nextB - b);
                if (length != 0) return length;
                while (a < nextA) {
                    int number = Character.compare(left.charAt(a++), right.charAt(b++));
                    if (number != 0) return number;
                }
                a = nextA;
                b = nextB;
            } else {
                int letter = Character.compare(Character.toLowerCase(x), Character.toLowerCase(y));
                if (letter != 0) return letter;
                a++;
                b++;
            }
        }
        int remaining = Integer.compare(left.length() - a, right.length() - b);
        return remaining == 0 ? left.compareTo(right) : remaining;
    }
}
