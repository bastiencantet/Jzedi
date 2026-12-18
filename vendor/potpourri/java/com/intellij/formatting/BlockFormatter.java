package com.intellij.formatting;

import com.intellij.lang.LanguageFormatting;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings.IndentOptions;
import com.intellij.util.IncorrectOperationException;
import java.util.*;

/** Plan against a stable PSI revision and apply only whitespace edits in reverse order. */
public final class BlockFormatter {
    private record Edit(TextRange range, String value) {}
    private final FormattingContext context;
    private final FormattingModel model;
    private final Document document;
    private final String source;
    private final IndentOptions options;
    private final List<Edit> edits = new ArrayList<>();
    private final Map<Alignment,Integer> columns = new IdentityHashMap<>();
    private final Set<Wrap> broken = Collections.newSetFromMap(new IdentityHashMap<>());
    private int visited;
    private int inserted;

    private BlockFormatter(FormattingContext context, FormattingModel model, Document document) {
        this.context = context;
        this.model = model;
        this.document = document;
        source = document.getText();
        options = context.getCodeStyleSettings().getIndentOptionsByFile(context.getContainingFile());
    }

    public static void format(FormattingContext context, Document document) {
        var builder = LanguageFormatting.INSTANCE.forContext(context.getPsiElement());
        if (builder == null) return;
        var model = builder.createModel(context);
        if (model.getDocumentModel().getDocument() != document)
            throw new IncorrectOperationException("Formatter returned a different document");
        var plan = new BlockFormatter(context, model, document);
        plan.visit(model.getRootBlock(), 0, 0);
        if (plan.edits.isEmpty()) return;
        if (!document.isWritable() || !document.getText().equals(plan.source))
            throw new IncorrectOperationException("Read-only or stale formatting target");
        ProgressManager.checkCanceled();
        for (int i = plan.edits.size() - 1; i >= 0; i--) {
            var edit = plan.edits.get(i);
            model.replaceWhiteSpace(edit.range(), edit.value());
        }
        model.commitChanges();
    }

    private void visit(Block parent, int base, int depth) {
        ProgressManager.checkCanceled();
        if (depth > 256 || ++visited > 100000) throw new IncorrectOperationException("Formatting tree limit exceeded");
        var bounds = parent.getTextRange();
        if (bounds.getEndOffset() > source.length()) throw new IncorrectOperationException("Block outside document");
        if (parent.isLeaf()) return;
        List<Block> children = parent.getSubBlocks();
        Block left = null;
        int previous = bounds.getStartOffset();
        for (Block child : children) {
            var range = child.getTextRange();
            if (!bounds.contains(range) || previous > range.getStartOffset())
                throw new IncorrectOperationException("Overlapping formatting blocks");
            var gap = new TextRange(previous, range.getStartOffset());
            int indent = indentation(child.getIndent(), base, left == null);
            int start = range.getStartOffset();
            int col = start - document.getLineStartOffset(document.getLineNumber(start));
            if (child.getAlignment() != null) {
                var alignment = child.getAlignment();
                boolean right = alignment instanceof Alignment.Group g && g.anchor == Alignment.Anchor.RIGHT;
                int width = right ? range.getLength() : 0;
                var existing = columns.putIfAbsent(alignment, col + width);
                if (existing != null) indent = Math.max(0, existing - width);
            }
            if (left != null && context.getFormattingRange().contains(gap)) {
                var spacing = parent.getSpacing(left, child);
                if (spacing != Spacing.getReadOnlySpacing()) planGap(gap, spacing, child, indent, col);
            }
            visit(child, indent, depth + 1);
            previous = range.getEndOffset();
            left = child;
        }
    }

    private int indentation(Indent indent, int base, boolean first) {
        if (indent == null) return base;
        var type = indent.getType();
        int count = indent instanceof Indent.Value value ? value.spaces : 0;
        if (indent instanceof Indent.Value value && value.absolute) base = 0;
        if (type == Indent.Type.NORMAL) count = options.INDENT_SIZE;
        else if (type == Indent.Type.OUTDENT_NORMAL) count = -options.INDENT_SIZE;
        else if (type == Indent.Type.OUTDENT_SPACES) count = -count;
        else if (type == Indent.Type.LABEL) count = options.LABEL_INDENT_SIZE;
        else if (type == Indent.Type.CONTINUATION || type == Indent.Type.CONTINUATION_WITHOUT_FIRST && !first)
            count = options.CONTINUATION_INDENT_SIZE;
        return (int) Math.min(4096, Math.max(0, (long) base + count));
    }

    private void planGap(TextRange gap, Spacing spacing, Block child, int indent, int column) {
        String old = gap.substring(source);
        if (!old.isBlank()) return;
        int feeds = (int) old.chars().filter(c -> c == '\n').count();
        int lines = feeds, spaces = old.length();
        if (spacing instanceof Spacing.Rule rule) {
            if (rule.firstColumn && column == 0) return;
            lines = Math.max(rule.lines, rule.keep ? Math.min(feeds, 1 + rule.blanks) : 0);
            spaces = Math.max(rule.min, Math.min(feeds == 0 ? spaces : 0, rule.max));
            if (rule.condition != null) {
                boolean multiline = rule.dependencies.stream().anyMatch(r ->
                        document.getLineNumber(r.getStartOffset()) != document.getLineNumber(r.getEndOffset()));
                if (multiline == (rule.condition.getTrigger() == DependentSpacingRule.Trigger.HAS_LINE_FEEDS)) {
                    var min = DependentSpacingRule.Anchor.MIN_LINE_FEEDS;
                    var max = DependentSpacingRule.Anchor.MAX_LINE_FEEDS;
                    if (rule.condition.hasData(min)) lines = Math.max(lines, rule.condition.getData(min));
                    if (rule.condition.hasData(max)) lines = Math.min(lines, rule.condition.getData(max));
                }
            }
        }
        if (child.getWrap() instanceof Wrap.Value wrap && wrap.type != WrapType.NONE) {
            if (wrap.type == WrapType.ALWAYS || broken.contains(wrap) || broken.contains(wrap.parent)
                    || column + child.getTextRange().getLength() > context.getCodeStyleSettings().RIGHT_MARGIN) {
                lines = Math.max(1, lines);
                if (wrap.type == WrapType.CHOP_DOWN_IF_LONG) broken.add(wrap);
            }
        }
        if (context.getFormattingMode() != FormattingMode.REFORMAT) {
            if (feeds == 0) return;
            lines = feeds;
        }
        if (lines == 0 && spacing == null) return;
        if (lines > 4096 || lines < 0 || spaces < 0 || lines == 0 && spaces > 65536)
            throw new IncorrectOperationException("Invalid whitespace request");
        int tab = Math.max(1, options.TAB_SIZE);
        String prefix = options.USE_TAB_CHARACTER ? "\t".repeat(indent / tab) + " ".repeat(indent % tab) : " ".repeat(indent);
        String next = lines > 0 ? (old.contains("\r\n") ? "\r\n" : "\n").repeat(lines) + prefix : " ".repeat(spaces);
        if (!next.equals(old)) {
            if ((inserted += next.length()) > 4_194_304) throw new IncorrectOperationException("Formatting output too large");
            edits.add(new Edit(gap, next));
        }
    }
}
