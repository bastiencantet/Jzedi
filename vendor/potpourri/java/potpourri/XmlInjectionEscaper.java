package potpourri;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.LiteralTextEscaper;
import com.intellij.psi.PsiLanguageInjectionHost;

final class XmlInjectionEscaper<T extends PsiLanguageInjectionHost> extends LiteralTextEscaper<T> {
    private final TextRange content;
    private final boolean cdata;
    private final boolean oneLine;
    private TextRange lastRange;
    private XmlCharacterData lastDecoded;

    XmlInjectionEscaper(T host, TextRange content, boolean cdata, boolean oneLine) {
        super(host);
        this.content = content;
        this.cdata = cdata;
        this.oneLine = oneLine;
    }

    @Override public TextRange getRelevantTextRange() { return content; }
    @Override public boolean isOneLine() { return oneLine; }

    private XmlCharacterData decoded(TextRange range) {
        if (!range.equals(lastRange)) {
            lastDecoded = XmlCharacterData.read(myHost.getText(), range.getStartOffset(), range.getEndOffset(), cdata);
            lastRange = range;
        }
        return lastDecoded;
    }

    @Override public boolean decode(TextRange range, StringBuilder output) {
        if (!content.contains(range)) return false;
        output.append(decoded(range).value());
        return true;
    }

    @Override public int getOffsetInHost(int offset, TextRange range) {
        if (!content.contains(range)) return -1;
        var data = decoded(range);
        return offset < 0 || offset > data.value().length() ? -1 : data.toPhysical(offset);
    }
}
