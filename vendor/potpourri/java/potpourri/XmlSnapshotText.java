package potpourri;

import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.psi.LiteralTextEscaper;
import com.intellij.psi.xml.XmlElement;
import com.intellij.psi.xml.XmlTagChild;
import com.intellij.psi.xml.XmlText;
import com.intellij.util.IncorrectOperationException;
import java.util.Objects;

import static com.intellij.psi.xml.XmlElementType.XML_TEXT;
import static com.intellij.psi.xml.XmlTokenType.*;

final class XmlSnapshotText extends XmlSnapshot.Node implements XmlText, PsiLanguageInjectionHost {
    private final XmlTreeParser.Raw text;
    private volatile XmlCharacterData display;

    XmlSnapshotText(Element parent, XmlTreeParser.Raw raw) {
        super(parent, XML_TEXT, raw.start(), raw.end());
        text = raw;
        var content = raw.content();
        if (isCdata()) XmlSnapshot.token(this, XML_CDATA_START, start(), content.getStartOffset());
        var type = !isCdata() && getText().chars().allMatch(c -> c == ' ' || c == '\t' || c == '\r' || c == '\n')
                ? XML_REAL_WHITE_SPACE : XML_DATA_CHARACTERS;
        XmlSnapshot.contentTokens(this, content.getStartOffset(), content.getEndOffset(), type, !isCdata());
        if (isCdata()) XmlSnapshot.token(this, XML_CDATA_END, content.getEndOffset(), end());
    }

    boolean isCdata() { return text.kind() == XmlTreeParser.Kind.CDATA; }

    private XmlCharacterData display() {
        var current = display;
        if (current == null) {
            var range = text.content();
            display = current = XmlCharacterData.read(getText(), range.getStartOffset() - start(), range.getEndOffset() - start(), isCdata());
        }
        return current;
    }

    @Override public String getValue() { return display().value(); }
    @Override public int physicalToDisplay(int offset) { return display().toDisplay(offset); }
    @Override public int displayToPhysical(int offset) { return display().toPhysical(offset); }

    @Override public boolean isValidHost() { return isValid(); }

    @Override public PsiLanguageInjectionHost updateText(String value) {
        return xmlFile().edit(start(), end(), XmlCharacterData.escape(value, '\0'))
                .elementStartingAt(start(), XmlSnapshotText.class);
    }

    @Override public LiteralTextEscaper<XmlSnapshotText> createLiteralTextEscaper() {
        return new XmlInjectionEscaper<>(this, text.content().shiftLeft(start()), isCdata(), false);
    }

    @Override public void setValue(String value) {
        xmlFile().edit(start(), end(), XmlCharacterData.escape(value, '\0'));
    }

    @Override public void insertText(String text, int offset) {
        var value = getValue();
        Objects.checkIndex(offset, value.length() + 1);
        setValue(value.substring(0, offset) + text + value.substring(offset));
    }

    @Override public void removeText(int from, int to) {
        var value = getValue();
        Objects.checkFromToIndex(from, to, value.length());
        setValue(value.substring(0, from) + value.substring(to));
    }

    @Override public XmlElement insertAtOffset(XmlElement element, int offset) {
        if (!(element instanceof XmlTagChild) || !element.isValid())
            throw new IncorrectOperationException("Expected a live XML tag child");
        var value = getValue();
        Objects.checkIndex(offset, value.length() + 1);
        var left = XmlCharacterData.escape(value.substring(0, offset), '\0');
        var right = XmlCharacterData.escape(value.substring(offset), '\0');
        int newOffset = start() + left.length();
        var current = xmlFile().edit(start(), end(), left + element.getText() + right);
        return current.elementStartingAt(newOffset, XmlTagChild.class);
    }

    @Override public XmlText split(int displayOffset) {
        var value = getValue();
        Objects.checkIndex(displayOffset, value.length() + 1);
        if (displayOffset == 0) return this;
        if (displayOffset == value.length()) return null;
        throw new IncorrectOperationException("Splitting adjacent XML text nodes requires a mutable syntax tree");
    }

    @Override public void accept(PsiElementVisitor visitor) { dispatch(visitor, xml -> xml.visitXmlText(this)); }
}
