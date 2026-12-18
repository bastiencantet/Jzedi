package potpourri;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.psi.LiteralTextEscaper;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlElement;
import com.intellij.psi.xml.XmlTag;
import com.intellij.xml.XmlAttributeDescriptor;

import static com.intellij.psi.xml.XmlElementType.XML_ATTRIBUTE;
import static com.intellij.psi.xml.XmlElementType.XML_ATTRIBUTE_VALUE;
import static com.intellij.psi.xml.XmlTokenType.*;

final class XmlSnapshotAttribute extends XmlSnapshot.Node implements XmlAttribute {
    private final XmlTreeParser.Attribute attribute;
    private final XmlElement name;
    private final Value value;

    XmlSnapshotAttribute(Element parent, XmlTreeParser.Attribute attribute) {
        super(parent, XML_ATTRIBUTE, attribute.start(), attribute.end());
        this.attribute = attribute;
        var nameRange = attribute.name();
        name = new XmlSnapshot.Token(this, XML_NAME, nameRange.getStartOffset(), nameRange.getEndOffset());
        if (attribute.equalsSign() != null) {
            var assignment = attribute.equalsSign();
            XmlSnapshot.token(this, TAG_WHITE_SPACE, nameRange.getEndOffset(), assignment.getStartOffset());
            XmlSnapshot.token(this, XML_EQ, assignment.getStartOffset(), assignment.getEndOffset());
            XmlSnapshot.token(this, TAG_WHITE_SPACE, assignment.getEndOffset(),
                    attribute.value() == null ? end() : attribute.value().start());
        }
        value = attribute.value() == null ? null : new Value(this, attribute.value());
    }

    @Override public String getName() { return name.getText(); }
    @Override public String getLocalName() { return XmlSnapshot.localName(getName()); }
    @Override public String getNamespacePrefix() { return XmlSnapshot.prefix(getName()); }
    @Override public XmlElement getNameElement() { return name; }
    @Override public String getNamespace() {
        if (isNamespaceDeclaration()) return XmlSnapshotTag.XMLNS_NAMESPACE;
        String prefix = getNamespacePrefix();
        return prefix.isEmpty() ? "" : getParent().getNamespaceByPrefix(prefix);
    }
    @Override public XmlTag getParent() { return (XmlTag) super.getParent(); }
    @Override public String getValue() { return value == null ? null : value.getValue(); }
    @Override public String getDisplayValue() { return value == null ? null : value.decoded().value(); }
    @Override public int physicalToDisplay(int offset) {
        return value == null || offset < 0 || offset > value.content.getLength() ? -1 : value.decoded().toDisplay(offset);
    }
    @Override public int displayToPhysical(int offset) {
        return value == null || offset < 0 || offset > value.decoded().value().length() ? -1 : value.decoded().toPhysical(offset);
    }
    @Override public TextRange getValueTextRange() {
        return value == null ? TextRange.EMPTY_RANGE : value.content.shiftLeft(value.getTextRange().getStartOffset());
    }
    @Override public boolean isNamespaceDeclaration() {
        return getName().equals("xmlns") || getNamespacePrefix().equals("xmlns");
    }
    @Override public XmlAttributeDescriptor getDescriptor() { return null; }
    @Override public XmlAttributeValue getValueElement() { return value; }

    @Override public void setValue(String value) { replaceValue(value); }

    XmlAttribute replaceValue(String value) {
        if (value == null) {
            delete();
            return null;
        }
        char quote = attribute.value() == null ? '"' : attribute.value().quote();
        if (quote == 0) quote = '"';
        String quoted = quote + XmlCharacterData.escape(value, quote) + quote;
        int offset = attribute.value() == null ? end() : attribute.value().start();
        if (attribute.equalsSign() == null) quoted = "=" + quoted;
        return xmlFile().edit(offset, end(), quoted).elementStartingAt(start(), XmlAttribute.class);
    }

    @Override public XmlAttribute setName(String name) {
        return xmlFile().edit(start(), attribute.name().getEndOffset(), XmlSnapshot.requireName(name))
                .elementStartingAt(start(), XmlAttribute.class);
    }

    @Override public void accept(PsiElementVisitor visitor) { dispatch(visitor, xml -> xml.visitXmlAttribute(this)); }

    private static final class Value extends XmlSnapshot.Node implements XmlAttributeValue, PsiLanguageInjectionHost {
        private final TextRange content;
        private volatile XmlCharacterData display;

        Value(Element parent, XmlTreeParser.Value value) {
            super(parent, XML_ATTRIBUTE_VALUE, value.start(), value.end());
            content = value.content();
            XmlSnapshot.token(this, XML_ATTRIBUTE_VALUE_START_DELIMITER, start(), content.getStartOffset());
            XmlSnapshot.contentTokens(this, content.getStartOffset(), content.getEndOffset(), XML_ATTRIBUTE_VALUE_TOKEN, true);
            XmlSnapshot.token(this, XML_ATTRIBUTE_VALUE_END_DELIMITER, content.getEndOffset(), end());
        }
        @Override public boolean isValidHost() { return isValid(); }

        @Override public PsiLanguageInjectionHost updateText(String text) {
            var updated = ((XmlSnapshotAttribute) getParent()).replaceValue(text);
            return updated == null ? null : (PsiLanguageInjectionHost) updated.getValueElement();
        }

        @Override public LiteralTextEscaper<Value> createLiteralTextEscaper() {
            return new XmlInjectionEscaper<>(this, content.shiftLeft(start()), false, true);
        }

        @Override public String getValue() { return content.substring(xmlFile().source); }
        @Override public TextRange getValueTextRange() { return content.isEmpty() ? getTextRange() : content; }
        XmlCharacterData decoded() {
            var result = display;
            if (result == null) {
                String raw = getValue();
                display = result = XmlCharacterData.read(raw, 0, raw.length(), false);
            }
            return result;
        }
        @Override public void accept(PsiElementVisitor visitor) { dispatch(visitor, xml -> xml.visitXmlAttributeValue(this)); }
    }
}
