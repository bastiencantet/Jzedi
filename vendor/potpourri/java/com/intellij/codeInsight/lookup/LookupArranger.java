package com.intellij.codeInsight.lookup;

import com.intellij.codeInsight.completion.PrefixMatcher;
import com.intellij.openapi.util.Pair;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

public abstract class LookupArranger implements WeighingContext {
    protected final List<LookupElement> myItems = new ArrayList<>();
    private final Map<LookupElement, PrefixMatcher> matchers = new IdentityHashMap<>();
    private Predicate<LookupElement> additionalMatcher = ignored -> true;

    public void addElement(LookupElement item, LookupElementPresentation presentation) {
        Objects.requireNonNull(presentation);
        myItems.add(Objects.requireNonNull(item));
    }

    public void registerMatcher(LookupElement item, PrefixMatcher matcher) { matchers.put(item, Objects.requireNonNull(matcher)); }
    public void registerAdditionalMatcher(Predicate<LookupElement> matcher) { additionalMatcher = Objects.requireNonNull(matcher); }
    public Predicate<LookupElement> getAdditionalMatcher() { return additionalMatcher; }

    @Override public String itemPattern(LookupElement element) { return itemMatcher(element).getPrefix(); }
    @Override public PrefixMatcher itemMatcher(LookupElement element) { return matchers.getOrDefault(element, PrefixMatcher.ALWAYS_TRUE); }
    public void itemSelected(LookupElement element, char completionChar) {}
    public void prefixReplaced(Lookup lookup, String prefix) {
        matchers.replaceAll((item, matcher) -> matcher.cloneWithPrefix(prefix));
    }
    public void prefixChanged(Lookup lookup) {}
    protected void rebuildItemCache() {}

    protected boolean isTopPriorityItem(LookupElement item) {
        var ranked = item.as(com.intellij.codeInsight.completion.PrioritizedLookupElement.CLASS_CONDITION_KEY);
        return ranked != null && ranked.getPriority() > 0;
    }

    protected List<LookupElement> retainItems(Set<LookupElement> items) {
        var removed = new ArrayList<LookupElement>();
        myItems.removeIf(item -> {
            if (items.contains(item)) return false;
            removed.add(item);
            matchers.remove(item);
            return true;
        });
        return removed;
    }

    public abstract Pair<List<LookupElement>, Integer> arrangeItems(Lookup lookup, boolean onExplicitAction);
    public abstract LookupArranger createEmptyCopy();

    protected List<LookupElement> getPrefixItems(boolean startOnly) {
        return myItems.stream().filter(item -> isPrefixItem(item, startOnly)).toList();
    }

    protected List<LookupElement> getTopPriorityItems() {
        return getMatchingItems().stream().filter(this::isTopPriorityItem).toList();
    }

    protected boolean isPrefixItem(LookupElement item, boolean startOnly) {
        var matcher = itemMatcher(item);
        return item.isValid() && additionalMatcher.test(item)
                && (startOnly ? matcher.isStartMatch(item) : matcher.prefixMatches(item));
    }

    public List<LookupElement> getMatchingItems() { return getPrefixItems(false); }
    public boolean isCompletion() { return false; }
    public void prefixTruncated(LookupEx lookup, int hideOffset) {
        if (lookup.getEditor().getCaretModel().getOffset() < hideOffset) lookup.hideLookup(false);
    }
    protected boolean supportCustomCaches(LookupElement element) { return false; }

    public Map<LookupElement, List<Pair<String, Object>>> getRelevanceObjects(Iterable<? extends LookupElement> items,
                                                                              boolean hideSingleValued) {
        var result = new LinkedHashMap<LookupElement, List<Pair<String, Object>>>();
        for (var item : items) {
            var rank = item.as(com.intellij.codeInsight.completion.PrioritizedLookupElement.CLASS_CONDITION_KEY);
            if (rank == null) result.put(item, List.of());
            else result.put(item, List.of(Pair.create("priority", rank.getPriority()),
                    Pair.create("grouping", rank.getGrouping()), Pair.create("explicitProximity", rank.getExplicitProximity())));
        }
        return result;
    }
}
