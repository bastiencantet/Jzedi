package com.intellij.psi;

import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlComment;
import com.intellij.psi.xml.XmlDecl;
import com.intellij.psi.xml.XmlDoctype;
import com.intellij.psi.xml.XmlDocument;
import com.intellij.psi.xml.XmlElement;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlProcessingInstruction;
import com.intellij.psi.xml.XmlProlog;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlText;
import com.intellij.psi.xml.XmlToken;

public abstract class XmlElementVisitor extends PsiElementVisitor {
    public void visitXmlElement(XmlElement element) { visitElement(element); }
    public void visitXmlFile(XmlFile file) { visitFile(file); }
    public void visitXmlAttribute(XmlAttribute attribute) { visitXmlElement(attribute); }
    public void visitXmlComment(XmlComment comment) { visitXmlElement(comment); }
    public void visitXmlDecl(XmlDecl declaration) { visitXmlElement(declaration); }
    public void visitXmlDocument(XmlDocument document) { visitXmlElement(document); }
    public void visitXmlProlog(XmlProlog prolog) { visitXmlElement(prolog); }
    public void visitXmlText(XmlText text) { visitXmlElement(text); }
    public void visitXmlTag(XmlTag tag) { visitXmlElement(tag); }
    public void visitXmlToken(XmlToken token) { visitXmlElement(token); }
    public void visitXmlAttributeValue(XmlAttributeValue value) { visitXmlElement(value); }
    public void visitXmlDoctype(XmlDoctype doctype) { visitXmlElement(doctype); }
    public void visitXmlProcessingInstruction(XmlProcessingInstruction instruction) { visitXmlElement(instruction); }
}
