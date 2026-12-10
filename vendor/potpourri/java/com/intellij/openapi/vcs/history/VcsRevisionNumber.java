package com.intellij.openapi.vcs.history;

public interface VcsRevisionNumber extends Comparable<VcsRevisionNumber> {
    VcsRevisionNumber NULL = new VcsRevisionNumber() {
        @Override public String asString() { return ""; }
        @Override public int compareTo(VcsRevisionNumber other) { return 0; }
    };

    String asString();
}
