package com.intellij.execution.filters;

import com.intellij.openapi.editor.markup.TextAttributes;
import java.util.List;

public interface Filter {
    Result applyFilter(String line, int entireLength);

    enum NextAction { EXIT, CONTINUE_FILTERING }

    class ResultItem {
        private final int start, end;
        private final HyperlinkInfo hyperlink;
        private final TextAttributes attributes;

        public ResultItem(int start, int end, HyperlinkInfo hyperlink, TextAttributes attributes) {
            this.start = start;
            this.end = end;
            this.hyperlink = hyperlink;
            this.attributes = attributes;
        }

        public int getHighlightStartOffset() { return start; }
        public int getHighlightEndOffset() { return end; }
        public TextAttributes getHighlightAttributes() { return attributes; }
        public HyperlinkInfo getHyperlinkInfo() { return hyperlink; }
        public int getHighlighterLayer() { return 5900; }
    }

    class Result extends ResultItem {
        private final List<ResultItem> items;
        private NextAction next = NextAction.EXIT;

        public Result(int start, int end, HyperlinkInfo hyperlink) { this(start, end, hyperlink, null); }

        public Result(int start, int end, HyperlinkInfo hyperlink, TextAttributes attributes) {
            super(start, end, hyperlink, attributes);
            items = List.of(this);
        }

        public Result(List<? extends ResultItem> items) {
            super(0, 0, null, null);
            this.items = List.copyOf(items);
        }

        public List<ResultItem> getResultItems() { return items; }
        public NextAction getNextAction() { return next; }
        public void setNextAction(NextAction value) { next = value; }
    }
}
