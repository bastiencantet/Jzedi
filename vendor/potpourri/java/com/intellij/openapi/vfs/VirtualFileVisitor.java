package com.intellij.openapi.vfs;

import java.util.Objects;

public abstract class VirtualFileVisitor<T> {
    public static final Option NO_FOLLOW_SYMLINKS = new Option(-1);
    public static final Option SKIP_ROOT = new Option(-1);
    public static final Option ONE_LEVEL_DEEP = limit(1);
    public static final Result CONTINUE = new Result(false, null);
    public static final Result SKIP_CHILDREN = new Result(true, null);

    private final boolean skipRoot;
    private final int depthLimit;
    private T value;

    protected VirtualFileVisitor(Option... options) {
        boolean skip = false;
        int maximumDepth = -1;
        for (Option option : options) {
            if (option == SKIP_ROOT) skip = true;
            else if (option != NO_FOLLOW_SYMLINKS && option != null) maximumDepth = option.depthLimit;
        }
        skipRoot = skip;
        depthLimit = maximumDepth;
    }

    public static Option limit(int depth) { return new Option(depth); }

    public static Result skipTo(VirtualFile parent) {
        return new Result(true, Objects.requireNonNull(parent));
    }

    public boolean visitFile(VirtualFile file) { return true; }

    public Result visitFileEx(VirtualFile file) {
        return visitFile(file) ? CONTINUE : SKIP_CHILDREN;
    }

    public void afterChildrenVisited(VirtualFile file) {}
    public Iterable<VirtualFile> getChildrenIterable(VirtualFile file) { return null; }

    public final void setValueForChildren(T value) { this.value = value; }
    public final T getCurrentValue() { return value; }

    boolean visitsRoot() { return !skipRoot; }
    boolean mayDescend(int depth) { return depthLimit < 0 || depth < depthLimit; }

    public static class Option {
        private final int depthLimit;
        private Option(int depthLimit) { this.depthLimit = depthLimit; }
    }

    public static final class Result {
        public final boolean skipChildren;
        public final VirtualFile skipToParent;

        private Result(boolean skipChildren, VirtualFile skipToParent) {
            this.skipChildren = skipChildren;
            this.skipToParent = skipToParent;
        }
    }

    public static class VisitorException extends RuntimeException {
        public VisitorException(Throwable cause) { super(cause); }
    }
}
