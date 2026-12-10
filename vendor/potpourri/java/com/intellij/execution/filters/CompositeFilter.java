package com.intellij.execution.filters;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.util.Consumer;
import java.util.ArrayList;
import java.util.List;

public final class CompositeFilter implements Filter {
    private final Project project;
    private final List<Filter> filters;

    public CompositeFilter(Project project, List<? extends Filter> filters) {
        this.project = project;
        this.filters = List.copyOf(filters);
    }

    public Result applyFilter(String line, int entireLength) {
        if (project.isDisposed()) return null;
        var items = new ArrayList<ResultItem>();
        for (Filter filter : filters) {
            Result match = filter.applyFilter(line, entireLength);
            if (match == null) continue;
            items.addAll(match.getResultItems());
            if (match.getNextAction() == NextAction.EXIT) break;
        }
        return items.isEmpty() ? null : new Result(items);
    }

    public boolean shouldRunHeavy() {
        return !project.isDisposed() && filters.stream()
                .anyMatch(filter -> filter instanceof FilterMixin mixin && mixin.shouldRunHeavy());
    }

    public void applyHeavyFilter(Document document, int offset, int line, Consumer<Object> result) {
        if (project.isDisposed()) return;
        for (Filter filter : filters)
            if (filter instanceof FilterMixin mixin && mixin.shouldRunHeavy())
                mixin.applyHeavyFilter(document, offset, line, result);
    }
}
