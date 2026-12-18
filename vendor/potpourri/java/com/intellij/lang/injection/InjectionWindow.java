package com.intellij.lang.injection;

import com.intellij.injected.editor.DocumentWindow;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.Segment;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.util.text.StringOperation;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

final class InjectionWindow extends UserDataHolderBase implements DocumentWindow {
    private static final Pattern LINE_BREAK = Pattern.compile("\\r\\n|\\r|\\n");

    static final class Place implements PsiLanguageInjectionHost.Shred {
        private final PsiLanguageInjectionHost host;
        private final TextRange relative;
        private final TextRange injected;
        private final String prefix;
        private final String suffix;
        private final int[] offsets;
        private final boolean oneLine;
        private volatile boolean disposed;

        Place(PsiLanguageInjectionHost host, TextRange relative, TextRange injected, String prefix, String suffix,
                int[] offsets, boolean oneLine) {
            this.host = host;
            this.relative = relative;
            this.injected = injected;
            this.prefix = prefix;
            this.suffix = suffix;
            this.offsets = offsets;
            this.oneLine = oneLine;
        }

        TextRange payload() { return new TextRange(injected.getStartOffset() + prefix.length(), injected.getEndOffset() - suffix.length()); }
        @Override public Segment getHostRangeMarker() { return new TextRange(offsets[0], offsets[offsets.length - 1]); }
        @Override public TextRange getRangeInsideHost() { return relative; }
        @Override public boolean isValid() { return !disposed && host.isValidHost(); }
        @Override public void dispose() { disposed = true; }
        @Override public PsiLanguageInjectionHost getHost() { return host; }
        @Override public TextRange getRange() { return injected; }
        @Override public String getPrefix() { return prefix; }
        @Override public String getSuffix() { return suffix; }

        int hostOffset(int offset) {
            return offsets[Math.max(0, Math.min(offsets.length - 1, offset - payload().getStartOffset()))];
        }

        int injectedOffset(int offset) {
            int low = 0;
            int high = offsets.length;
            while (low < high) {
                int middle = (low + high) >>> 1;
                if (offsets[middle] <= offset) low = middle + 1;
                else high = middle;
            }
            int position = Math.max(0, low - 1);
            while (position > 0 && offsets[position - 1] == offsets[position]) position--;
            return payload().getStartOffset() + position;
        }
    }

    private final Document delegate;
    private final String text;
    private final List<Place> places;
    private final long stamp;
    private final BooleanSupplier valid;
    private final int[] breakStarts;
    private final int[] breakEnds;
    private final int[] hostLines;

    InjectionWindow(Document delegate, String text, List<Place> places, long stamp, BooleanSupplier valid) {
        this.delegate = delegate;
        this.text = text;
        this.places = List.copyOf(places);
        this.stamp = stamp;
        this.valid = valid;
        var breaks = LINE_BREAK.matcher(text).results().toList();
        breakStarts = breaks.stream().mapToInt(MatchResult::start).toArray();
        breakEnds = breaks.stream().mapToInt(MatchResult::end).toArray();
        hostLines = new int[breaks.size() + 1];
        for (int i = 0; i < hostLines.length; i++) hostLines[i] = delegate.getLineNumber(injectedToHost(getLineStartOffset(i)));
    }

    private InjectionWindow(InjectionWindow source) {
        delegate = source.delegate;
        text = source.text;
        places = source.places;
        stamp = source.stamp;
        valid = () -> true;
        hostLines = source.hostLines;
        breakStarts = source.breakStarts;
        breakEnds = source.breakEnds;
    }

    List<Place> places() { return places; }
    InjectionWindow snapshot() { return new InjectionWindow(this); }
    @Override public boolean isValid() { return valid.getAsBoolean(); }
    @Override public Document getDelegate() { return delegate; }
    @Override public String getText() { return text; }
    @Override public long getModificationStamp() { return stamp; }
    @Override public int getLineCount() { return breakEnds.length + 1; }

    @Override public int getLineNumber(int offset) {
        Objects.checkIndex(offset, text.length() + 1);
        int index = Arrays.binarySearch(breakEnds, offset);
        return index >= 0 ? index + 1 : -index - 1;
    }

    @Override public int getLineStartOffset(int line) {
        Objects.checkIndex(line, getLineCount());
        return line == 0 ? 0 : breakEnds[line - 1];
    }
    @Override public int getLineEndOffset(int line) {
        Objects.checkIndex(line, getLineCount());
        return line == breakStarts.length ? text.length() : breakStarts[line];
    }
    @Override public int getLineSeparatorLength(int line) {
        Objects.checkIndex(line, getLineCount());
        return line == breakStarts.length ? 0 : breakEnds[line] - breakStarts[line];
    }

    @Override public int injectedToHost(int offset) { return injectedToHost(offset, true); }

    int injectedToHost(int offset, boolean min) {
        Objects.checkIndex(offset, text.length() + 1);
        int candidate = -1;
        for (var place : places) {
            if (place.injected.contains(offset)) {
                int mapped = place.hostOffset(offset);
                candidate = candidate < 0 ? mapped : min ? Math.min(candidate, mapped) : Math.max(candidate, mapped);
            }
        }
        if (candidate < 0) throw new IllegalStateException("The injected range has no host at this offset");
        return candidate;
    }

    @Override public TextRange injectedToHost(TextRange range) {
        int start = injectedToHost(range.getStartOffset(), !range.isEmpty());
        int end = injectedToHost(range.getEndOffset(), false);
        return new TextRange(Math.min(start, end), Math.max(start, end));
    }

    @Override public int hostToInjected(int offset) {
        Place nearest = places.get(0);
        int best = Integer.MAX_VALUE;
        for (var place : places) {
            var hostRange = TextRange.create(place.getHostRangeMarker());
            if (hostRange.contains(offset)) return place.injectedOffset(offset);
            int distance = Math.min(Math.abs(hostRange.getStartOffset() - offset), Math.abs(hostRange.getEndOffset() - offset));
            if (distance < best) { nearest = place; best = distance; }
        }
        return nearest.injectedOffset(offset);
    }

    @Override public TextRange getHostRange(int offset) {
        for (var place : places) {
            var hostRange = TextRange.create(place.getHostRangeMarker());
            if (hostRange.contains(offset)) return hostRange;
        }
        return null;
    }

    @Override public int injectedToHostLine(int line) { return hostLines[Objects.checkIndex(line, hostLines.length)]; }
    @Override public Segment[] getHostRanges() { return places.stream().map(Place::getHostRangeMarker).toArray(Segment[]::new); }
    @Override public boolean areRangesEqual(DocumentWindow other) {
        return delegate == other.getDelegate() && Arrays.equals(getHostRanges(), other.getHostRanges());
    }

    @Override public boolean containsRange(int from, int to) {
        for (var place : places) if (TextRange.create(place.getHostRangeMarker()).containsRange(from, to)) return true;
        return false;
    }

    @Override public boolean isOneLine() { return places.stream().allMatch(place -> place.oneLine); }

    @Override public Collection<StringOperation> prepareReplaceString(int start, int end, CharSequence content) {
        throw new UnsupportedOperationException("The injected fragment is read-only");
    }

    List<TextRange> nonEditable() {
        var ranges = new java.util.ArrayList<TextRange>();
        for (var place : places) {
            var editable = place.payload();
            if (place.getRange().getStartOffset() < editable.getStartOffset())
                ranges.add(new TextRange(place.getRange().getStartOffset(), editable.getStartOffset()));
            if (place.getRange().getEndOffset() > editable.getEndOffset())
                ranges.add(new TextRange(editable.getEndOffset(), place.getRange().getEndOffset()));
        }
        return List.copyOf(ranges);
    }
}
