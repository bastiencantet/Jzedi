package com.intellij.psi.xml;

import com.intellij.openapi.util.Key;
import com.intellij.psi.PsiElement;
import com.intellij.psi.search.PsiElementProcessor;
import java.util.ArrayDeque;

public interface XmlElement extends PsiElement {
    Key<XmlElement> INCLUDING_ELEMENT = Key.create("XML.includingElement");
    Key<PsiElement> DEPENDING_ELEMENT = Key.create("XML.dependingElement");
    Key<Boolean> DO_NOT_VALIDATE = Key.create("XML.doNotValidate");
    XmlElement[] EMPTY_ARRAY = new XmlElement[0];

    default boolean processElements(PsiElementProcessor<? super PsiElement> processor, PsiElement place) {
        var pending = new ArrayDeque<PsiElement>();
        pending.push(this);
        while (!pending.isEmpty()) {
            var element = pending.pop();
            if (!processor.execute(element)) return false;
            var children = element.getChildren();
            for (int i = children.length - 1; i >= 0; i--) pending.push(children[i]);
        }
        return true;
    }

    default boolean skipValidation() { return Boolean.TRUE.equals(getUserData(DO_NOT_VALIDATE)); }
}
