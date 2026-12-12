package com.intellij.ide;

public interface RecentProjectsManager {
    Companion Companion = new Companion();

    static RecentProjectsManager getInstance() { return Companion.getInstance(); }
    boolean hasPath(String path);
    void removePath(String path);
    void updateLastProjectPath();

    final class Companion {
        private Companion() {}
        public RecentProjectsManager getInstance() { return RecentProjectsManagerBase.getInstanceEx(); }
    }
}
