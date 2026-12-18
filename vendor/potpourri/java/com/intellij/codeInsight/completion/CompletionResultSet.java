package com.intellij.codeInsight.completion;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.patterns.ElementPattern;
import com.intellij.patterns.StandardPatterns;
import com.intellij.util.Consumer;
import java.util.LinkedHashSet;
import java.util.Objects;

public abstract class CompletionResultSet implements Consumer<LookupElement> {
    protected final CompletionService myCompletionService;
    public final CompletionContributor contributor;
    private final PrefixMatcher matcher;
    private final java.util.function.Consumer<? super CompletionResult> consumer;
    private boolean stopped;

    protected CompletionResultSet(PrefixMatcher matcher, java.util.function.Consumer<? super CompletionResult> consumer,
                                  CompletionContributor contributor) {
        this.matcher = Objects.requireNonNull(matcher);
        this.consumer = Objects.requireNonNull(consumer);
        this.contributor = contributor;
        myCompletionService = CompletionService.getCompletionService();
    }

    public java.util.function.Consumer<? super CompletionResult> getConsumer() { return consumer; }
    @Override public void consume(LookupElement element) { addElement(element); }
    public abstract void addElement(LookupElement element);
    public void passResult(CompletionResult result) { consumer.accept(Objects.requireNonNull(result)); }
    public void startBatch() {}
    public void endBatch() {}

    public void addAllElements(Iterable<? extends LookupElement> elements) {
        startBatch();
        try {
            for (var element : elements) addElement(element);
        } finally {
            endBatch();
        }
    }

    public abstract CompletionResultSet withPrefixMatcher(PrefixMatcher matcher);
    public abstract CompletionResultSet withPrefixMatcher(String prefix);
    public abstract CompletionResultSet withRelevanceSorter(CompletionSorter sorter);
    public abstract CompletionResultSet caseInsensitive();
    public abstract void addLookupAdvertisement(String text);
    public PrefixMatcher getPrefixMatcher() { return matcher; }
    public boolean isStopped() { return stopped; }
    public void stopHere() { stopped = true; }

    public LinkedHashSet<CompletionResult> runRemainingContributors(CompletionParameters parameters, boolean pass) {
        var remaining = new LinkedHashSet<CompletionResult>();
        runRemainingContributors(parameters, result -> {
            if (pass) passResult(result);
            remaining.add(result);
        });
        return remaining;
    }

    public void runRemainingContributors(CompletionParameters parameters, Consumer<? super CompletionResult> consumer) {
        runRemainingContributors(parameters, consumer, true);
    }

    public void runRemainingContributors(CompletionParameters parameters, Consumer<? super CompletionResult> consumer,
                                         boolean stop) {
        runRemainingContributors(parameters, consumer, stop, null);
    }

    public void runRemainingContributors(CompletionParameters parameters, Consumer<? super CompletionResult> consumer,
                                         boolean stop, CompletionSorter sorter) {
        if (stop) stopHere();
        myCompletionService.getVariantsFromContributors(parameters, contributor, matcher, consumer, sorter);
    }

    public void restartCompletionOnPrefixChange(String prefix) {
        restartCompletionOnPrefixChange(StandardPatterns.string().equalTo(prefix));
    }

    public abstract void restartCompletionOnPrefixChange(ElementPattern<String> pattern);

    public void restartCompletionOnAnyPrefixChange() { restartCompletionOnPrefixChange(StandardPatterns.string()); }

    public abstract void restartCompletionWhenNothingMatches();
}
