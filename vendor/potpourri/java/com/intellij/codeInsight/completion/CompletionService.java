package com.intellij.codeInsight.completion;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementWeigher;
import com.intellij.codeInsight.lookup.WeighingContext;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiFile;
import com.intellij.patterns.ElementPattern;
import com.intellij.util.Consumer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

public abstract class CompletionService {
    private static final CompletionService INSTANCE = new LocalService();

    public static CompletionService getCompletionService() { return INSTANCE; }

    public abstract void setAdvertisementText(String text);
    public abstract CompletionResultSet createResultSet(CompletionParameters parameters,
            Consumer<? super CompletionResult> consumer, CompletionContributor contributor, PrefixMatcher matcher);
    protected abstract String suggestPrefix(CompletionParameters parameters);
    protected abstract PrefixMatcher createMatcher(String prefix, boolean caseInsensitive);
    public abstract CompletionProcess getCurrentCompletion();
    public abstract CompletionSorter defaultSorter(CompletionParameters parameters, PrefixMatcher matcher);
    public abstract CompletionSorter emptySorter();

    public void getVariantsFromContributors(CompletionParameters parameters, CompletionContributor from,
                                            Consumer<? super CompletionResult> consumer) {
        getVariantsFromContributors(parameters, from, createMatcher(suggestPrefix(parameters), false), consumer);
    }

    protected void getVariantsFromContributors(CompletionParameters parameters, CompletionContributor from,
                                               PrefixMatcher matcher, Consumer<? super CompletionResult> consumer) {
        getVariantsFromContributors(parameters, from, matcher, consumer, null);
    }

    protected void getVariantsFromContributors(CompletionParameters parameters, CompletionContributor from,
            PrefixMatcher matcher, Consumer<? super CompletionResult> consumer, CompletionSorter sorter) {
        boolean run = from == null;
        for (var contributor : CompletionContributor.forParameters(parameters)) {
            ProgressManager.checkCanceled();
            if (!run) {
                run = contributor == from;
                continue;
            }
            var results = createResultSet(parameters, consumer, contributor, matcher);
            if (sorter != null) results = results.withRelevanceSorter(sorter);
            getVariantsFromContributor(parameters, contributor, results);
            if (results.isStopped()) break;
        }
    }

    public void getVariantsFromContributor(CompletionParameters parameters, CompletionContributor contributor,
                                           CompletionResultSet results) {
        contributor.fillCompletionVariants(parameters, results);
    }

    public void performCompletion(CompletionParameters parameters, Consumer<? super CompletionResult> consumer) {
        var seen = new HashSet<LookupElement>();
        getVariantsFromContributors(parameters, null, result -> {
            if (seen.add(result.getLookupElement())) consumer.consume(result);
        });
    }

    /** Collects displayable results and retains the document revision for selecting one of them. */
    public CompletionSession collectVariants(CompletionParameters parameters) {
        return ApplicationManager.getApplication().runReadAction((com.intellij.openapi.util.Computable<CompletionSession>) () -> collectOnRead(parameters));
    }

    /** Builds a completion query from the current caret and the committed file revision. */
    public static CompletionParameters parametersAtCaret(Editor editor, PsiFile file, CompletionType type, boolean autoPopup) {
        int offset = editor.getCaretModel().getCurrentCaret().getSelectionEnd();
        var position = file.findElementAt(autoPopup && offset > 0 ? offset - 1 : offset);
        if (position == null && offset > 0) position = file.findElementAt(offset - 1);
        if (position == null || !position.isValid() || !position.getTextRange().containsInclusive(offset)) position = file;
        return new CompletionParameters(position, file, type, offset, autoPopup ? 0 : 1, editor, () -> autoPopup);
    }

    /** Uses the same revision and insertion protocol for explicitly provided lookup items. */
    public CompletionSession collectLookupItems(CompletionParameters parameters, String prefix, LookupElement[] items) {
        var document = parameters.getEditor().getDocument();
        int offset = parameters.getOffset();
        if (prefix.length() > offset || !document.getText().regionMatches(true, offset - prefix.length(), prefix, 0, prefix.length()))
            throw new IllegalArgumentException("The lookup prefix is not present at the editor caret");
        var matcher = createMatcher(prefix, false);
        var sorter = defaultSorter(parameters, matcher);
        var results = new ArrayList<CompletionResult>();
        for (var item : items) {
            if (!item.isValid()) continue;
            var result = CompletionResult.wrap(item, matcher, sorter);
            if (result != null) results.add(result);
        }
        sortResults(results);
        return new CompletionSession(parameters, document.getModificationStamp(), offset - prefix.length(), prefix, results, new Requests());
    }

    private CompletionSession collectOnRead(CompletionParameters parameters) {
        var document = parameters.getEditor().getDocument();
        long stamp = document.getModificationStamp();
        int offset = parameters.getOffset();
        String prefix = suggestPrefix(parameters);
        var results = new ArrayList<CompletionResult>();
        var requests = new Requests();
        var local = this instanceof LocalService service ? service : null;
        var previous = local == null ? null : local.job.get();
        if (local != null) local.job.set(new Job(parameters.getProcess(), requests));
        try {
            performCompletion(parameters, results::add);
            sortResults(results);
        } finally {
            if (local != null) {
                if (previous == null) local.job.remove();
                else local.job.set(previous);
            }
        }
        if (stamp != document.getModificationStamp()) throw new IllegalStateException("Document changed during completion");
        return new CompletionSession(parameters, stamp, offset - prefix.length(), prefix, results, requests);
    }

    private static void sortResults(List<CompletionResult> results) {
        var groups = new IdentityHashMap<CompletionSorter, List<Integer>>();
        for (int i = 0; i < results.size(); i++) {
            groups.computeIfAbsent(results.get(i).getSorter(), ignored -> new ArrayList<>()).add(i);
        }
        groups.forEach((sorter, indexes) -> {
            if (!(sorter instanceof CompletionSorter.Ordered ordered) || indexes.size() < 2) return;
            var group = new ArrayList<CompletionResult>();
            for (int index : indexes) group.add(results.get(index));
            ordered.sort(group);
            for (int i = 0; i < indexes.size(); i++) results.set(indexes.get(i), group.get(i));
        });
    }

    public static boolean isStartMatch(LookupElement element, WeighingContext context) {
        return getItemMatcher(element, context).isStartMatch(element);
    }

    public static PrefixMatcher getItemMatcher(LookupElement element, WeighingContext context) {
        return context.itemMatcher(element);
    }

    static final class Requests {
        final List<String> advertisements = new ArrayList<>();
        final List<ElementPattern<String>> restartPatterns = new ArrayList<>();
        boolean restartIfEmpty;
    }

    private record Job(CompletionProcess process, Requests requests) {}

    private static final class LocalService extends CompletionService {
        private final ThreadLocal<Job> job = new ThreadLocal<>();
        private final CompletionSorter empty = new CompletionSorter.Ordered(List.of());
        private final CompletionSorter byPrefix = empty.weigh(new LookupElementWeigher("startMatch") {
            @Override public Comparable<?> weigh(LookupElement element, WeighingContext context) {
                return !isStartMatch(element, context);
            }
        }).weigh(rankWeigher("priority", rank -> -rank.getPriority()))
                .weigh(rankWeigher("explicitProximity", rank -> -(long) rank.getExplicitProximity()))
                .weigh(rankWeigher("grouping", rank -> -(long) rank.getGrouping()));

        private static LookupElementWeigher rankWeigher(String id,
                java.util.function.Function<PrioritizedLookupElement<?>, Number> rank) {
            return new LookupElementWeigher(id) {
                @Override public Comparable<?> weigh(LookupElement element, WeighingContext context) {
                    var value = element.as(PrioritizedLookupElement.CLASS_CONDITION_KEY);
                    return value == null ? 0.0 : rank.apply(value).doubleValue();
                }
            };
        }

        @Override public void setAdvertisementText(String text) {
            var active = job.get();
            if (active == null) throw new IllegalStateException("No active completion query");
            active.requests().advertisements.add(Objects.requireNonNull(text));
        }

        @Override public CompletionResultSet createResultSet(CompletionParameters parameters,
                Consumer<? super CompletionResult> consumer, CompletionContributor contributor, PrefixMatcher matcher) {
            var active = job.get();
            var requests = active == null ? new Requests() : active.requests();
            return new Results(matcher, consumer::consume, contributor, defaultSorter(parameters, matcher), new Stop(), requests);
        }

        @Override protected String suggestPrefix(CompletionParameters parameters) {
            var text = parameters.getEditor().getDocument().getCharsSequence();
            int end = parameters.getOffset();
            if (end < 0 || end > text.length()) throw new IllegalArgumentException("Invalid document completion offset");
            int start = end;
            while (start > 0) {
                int point = Character.codePointBefore(text, start);
                if (!Character.isJavaIdentifierPart(point)) break;
                start -= Character.charCount(point);
            }
            return text.subSequence(start, end).toString();
        }

        @Override protected PrefixMatcher createMatcher(String prefix, boolean caseInsensitive) {
            return new StartMatcher(prefix, caseInsensitive);
        }

        @Override public CompletionProcess getCurrentCompletion() {
            var active = job.get();
            return active == null ? null : active.process();
        }

        @Override public CompletionSorter defaultSorter(CompletionParameters parameters, PrefixMatcher matcher) { return byPrefix; }
        @Override public CompletionSorter emptySorter() { return empty; }
    }

    private static final class StartMatcher extends PrefixMatcher {
        private final boolean ignoreCase;

        StartMatcher(String prefix, boolean ignoreCase) {
            super(prefix);
            this.ignoreCase = ignoreCase;
        }

        @Override public boolean prefixMatches(String value) {
            return value.regionMatches(ignoreCase, 0, myPrefix, 0, myPrefix.length());
        }

        @Override public boolean prefixMatches(LookupElement element) {
            if (ignoreCase || element.isCaseSensitive()) return super.prefixMatches(element);
            for (String value : element.getAllLookupStrings()) {
                if (value.regionMatches(true, 0, myPrefix, 0, myPrefix.length())) return true;
            }
            return false;
        }

        @Override public boolean isStartMatch(LookupElement element) { return prefixMatches(element); }
        @Override public PrefixMatcher cloneWithPrefix(String prefix) { return new StartMatcher(prefix, ignoreCase); }
    }

    private static final class Stop {
        boolean requested;
    }

    private static final class Results extends CompletionResultSet {
        private final CompletionSorter sorter;
        private final Stop stop;
        private final Requests requests;

        Results(PrefixMatcher matcher, java.util.function.Consumer<? super CompletionResult> consumer,
                CompletionContributor contributor, CompletionSorter sorter, Stop stop, Requests requests) {
            super(matcher, consumer, contributor);
            this.sorter = sorter;
            this.stop = stop;
            this.requests = requests;
        }

        @Override public void addElement(LookupElement element) {
            ProgressManager.checkCanceled();
            if (!element.isValid()) return;
            var match = CompletionResult.wrap(element, getPrefixMatcher(), sorter);
            if (match != null) passResult(match);
        }

        @Override public CompletionResultSet withPrefixMatcher(PrefixMatcher matcher) {
            return new Results(matcher, getConsumer(), contributor, sorter, stop, requests);
        }

        @Override public CompletionResultSet withPrefixMatcher(String prefix) {
            return withPrefixMatcher(getPrefixMatcher().cloneWithPrefix(prefix));
        }

        @Override public CompletionResultSet withRelevanceSorter(CompletionSorter sorter) {
            return new Results(getPrefixMatcher(), getConsumer(), contributor, Objects.requireNonNull(sorter), stop, requests);
        }

        @Override public CompletionResultSet caseInsensitive() {
            return withPrefixMatcher(new StartMatcher(getPrefixMatcher().getPrefix(), true));
        }

        @Override public void addLookupAdvertisement(String text) { requests.advertisements.add(Objects.requireNonNull(text)); }
        @Override public boolean isStopped() { return stop.requested; }
        @Override public void stopHere() { stop.requested = true; }
        @Override public void restartCompletionOnPrefixChange(ElementPattern<String> pattern) {
            requests.restartPatterns.add(Objects.requireNonNull(pattern));
        }
        @Override public void restartCompletionWhenNothingMatches() { requests.restartIfEmpty = true; }
    }
}
