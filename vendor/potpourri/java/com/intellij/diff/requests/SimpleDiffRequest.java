package com.intellij.diff.requests;

import com.intellij.diff.contents.DiffContent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class SimpleDiffRequest extends ContentDiffRequest {
    private final String title;
    private final List<DiffContent> contents;
    private final List<String> titles;

    public SimpleDiffRequest(String title, DiffContent left, DiffContent right, String leftTitle, String rightTitle) {
        this(title, List.of(left, right), Arrays.asList(leftTitle, rightTitle));
    }

    public SimpleDiffRequest(String title, DiffContent left, DiffContent base, DiffContent right,
                             String leftTitle, String baseTitle, String rightTitle) {
        this(title, List.of(left, base, right), Arrays.asList(leftTitle, baseTitle, rightTitle));
    }

    public SimpleDiffRequest(String title, List<DiffContent> contents, List<String> titles) {
        if (contents.size() != titles.size()) throw new IllegalArgumentException("Expected one title per content");
        this.title = title;
        this.contents = List.copyOf(contents);
        // Missing side titles are permitted by the SDK.
        this.titles = Collections.unmodifiableList(new ArrayList<>(titles));
    }

    @Override public String getTitle() { return title; }
    @Override public List<DiffContent> getContents() { return contents; }
    @Override public List<String> getContentTitles() { return titles; }
    @Override public void onAssigned(boolean assigned) {
        super.onAssigned(assigned);
        contents.forEach(content -> content.onAssigned(assigned));
    }
    @Override public String toString() { return String.valueOf(title); }
}
