package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.lang.xml.XMLLanguage;
import com.intellij.openapi.fileTypes.LanguageFileType;
import com.intellij.openapi.project.Project;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlText;
import com.intellij.util.IncorrectOperationException;
import com.intellij.xml.util.XmlStringUtil;
import java.util.Objects;
import potpourri.XmlSnapshot;

public abstract class XmlElementFactory {
    public static XmlElementFactory getInstance(Project project) {
        if (Objects.requireNonNull(project).isDisposed()) throw new IllegalStateException("The XML project is closed");
        return project.getService(DetachedFactory.class);
    }

    public abstract XmlText createDisplayText(String displayText);
    public abstract XmlTag createXHTMLTagFromText(String text);
    public abstract XmlTag createHTMLTagFromText(String text);
    public abstract XmlTag createTagFromText(CharSequence text);
    public abstract XmlTag createTagFromText(CharSequence text, Language language);
    public abstract XmlAttribute createXmlAttribute(String name, String value);
    public abstract XmlAttribute createAttribute(String name, String value, PsiElement context);
    public abstract XmlAttribute createAttribute(String name, String value, Character quote, PsiElement context);

    private static final class DetachedFactory extends XmlElementFactory {
        private final Project project;

        private DetachedFactory(Project project) { this.project = project; }

        @Override public XmlText createDisplayText(String displayText) {
            var tag = createTagFromText("<text>" + XmlStringUtil.escapeString(displayText, false, false) + "</text>");
            var text = tag.getValue().getTextElements();
            if (text.length == 1) return text[0];
            if (displayText.isEmpty()) return createTagFromText("<text><![CDATA[]]></text>").getValue().getTextElements()[0];
            throw new IncorrectOperationException("The fragment did not produce XML text");
        }

        @Override public XmlTag createXHTMLTagFromText(String text) { return createTagFromText(text); }

        @Override public XmlTag createHTMLTagFromText(String text) {
            throw new UnsupportedOperationException("HTML fragment parsing requires an HTML parser");
        }

        @Override public XmlTag createTagFromText(CharSequence text) { return createTagFromText(text, XMLLanguage.INSTANCE); }

        @Override public XmlTag createTagFromText(CharSequence text, Language language) {
            if (!XmlSnapshot.supports(language)) throw new IncorrectOperationException("Expected an XML language");
            LanguageFileType type = language == XMLLanguage.INSTANCE ? com.intellij.ide.highlighter.XmlFileType.INSTANCE
                    : com.intellij.openapi.fileTypes.FileTypeManager.getInstance().findFileTypeByLanguage(language);
            if (type == null) throw new IncorrectOperationException("No file type for the XML dialect " + language.getID());
            var file = (XmlFile) PsiFileFactory.getInstance(project).createFileFromText("fragment.xml", type, text);
            var root = file.getRootTag();
            if (root == null || root.getTextRange().getEndOffset() != text.toString().stripTrailing().length())
                throw new IncorrectOperationException("The fragment must contain one XML tag");
            return root;
        }

        @Override public XmlAttribute createXmlAttribute(String name, String value) {
            return createAttribute(name, value, '"', null);
        }

        @Override public XmlAttribute createAttribute(String name, String value, PsiElement context) {
            return createAttribute(name, value, '"', context);
        }

        @Override public XmlAttribute createAttribute(String name, String value, Character quote, PsiElement context) {
            Objects.requireNonNull(name);
            Objects.requireNonNull(value);
            char delimiter = quote == null ? '"' : quote;
            if (delimiter != '"' && delimiter != '\'') throw new IncorrectOperationException("Expected an XML attribute quote");
            if (name.isEmpty() || name.chars().anyMatch(c -> c == '<' || c == '>' || c == '=' || c == '/' || c == '"'
                    || c == '\'' || Character.isWhitespace(c))) throw new IncorrectOperationException("Invalid XML attribute name");
            String escaped = XmlStringUtil.escapeString(value, true, false);
            if (delimiter == '\'') escaped = escaped.replace("'", "&apos;");
            var tag = createTagFromText("<element " + name + "=" + delimiter + escaped + delimiter + "/>",
                    context == null ? XMLLanguage.INSTANCE : context.getLanguage());
            var attribute = tag.getAttribute(name);
            if (attribute == null) throw new IncorrectOperationException("Invalid XML attribute " + name);
            return attribute;
        }
    }
}
