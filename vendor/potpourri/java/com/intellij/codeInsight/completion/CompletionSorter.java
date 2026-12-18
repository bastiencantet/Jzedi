package com.intellij.codeInsight.completion;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementWeigher;
import com.intellij.codeInsight.lookup.WeighingContext;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public abstract class CompletionSorter {
    public abstract CompletionSorter weighBefore(String id, LookupElementWeigher... weighers);
    public abstract CompletionSorter weighAfter(String id, LookupElementWeigher... weighers);
    public abstract CompletionSorter weigh(LookupElementWeigher weigher);

    public static CompletionSorter emptySorter() { return CompletionService.getCompletionService().emptySorter(); }

    public static CompletionSorter defaultSorter(CompletionParameters parameters, PrefixMatcher matcher) {
        return CompletionService.getCompletionService().defaultSorter(parameters, matcher);
    }

    static final class Ordered extends CompletionSorter {
        private final List<LookupElementWeigher> weighers;

        Ordered(List<LookupElementWeigher> weighers) { this.weighers = List.copyOf(weighers); }

        @Override public CompletionSorter weighBefore(String id, LookupElementWeigher... additions) {
            return insert(id, false, additions);
        }

        @Override public CompletionSorter weighAfter(String id, LookupElementWeigher... additions) {
            return insert(id, true, additions);
        }

        @Override public CompletionSorter weigh(LookupElementWeigher weigher) {
            var copy = new ArrayList<>(weighers);
            copy.add(Objects.requireNonNull(weigher));
            return new Ordered(copy);
        }

        private Ordered insert(String id, boolean after, LookupElementWeigher[] additions) {
            var copy = new ArrayList<>(weighers);
            int position = 0;
            while (position < copy.size() && !copy.get(position).toString().equals(id)) position++;
            if (position < copy.size() && after) position++;
            copy.addAll(position, Arrays.asList(additions));
            return new Ordered(copy);
        }

        void sort(List<CompletionResult> results) {
            for (int i = weighers.size() - 1; i >= 0; i--) {
                var weigher = weighers.get(i);
                var weights = new java.util.IdentityHashMap<CompletionResult, Comparable<?>>();
                for (var result : results) {
                    var matcher = result.getPrefixMatcher();
                    WeighingContext context = new WeighingContext() {
                        @Override public String itemPattern(LookupElement element) { return matcher.getPrefix(); }
                        @Override public PrefixMatcher itemMatcher(LookupElement element) { return matcher; }
                    };
                    weights.put(result, weigher.weigh(result.getLookupElement(), context));
                }
                results.sort((left, right) -> {
                    int order = compare(weights.get(left), weights.get(right));
                    return weigher.isNegated() ? -Integer.signum(order) : order;
                });
            }
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private static int compare(Comparable first, Comparable second) {
            if (first == second) return 0;
            if (first == null) return 1;
            if (second == null) return -1;
            return first.compareTo(second);
        }
    }
}
