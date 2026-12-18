package com.intellij.psi.impl.source.resolve.reference;

import com.intellij.openapi.paths.WebReference;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceProvider;
import com.intellij.util.ProcessingContext;
import java.util.ArrayList;
import java.util.regex.Pattern;

/** Token-local HTTP links. The host decides whether to open a selected target. */
public class ArbitraryPlaceUrlReferenceProvider extends PsiReferenceProvider {
    private static final Pattern LINK = Pattern.compile("(?i)(?<![a-z0-9+.-])https?://[^\\s<>\\\"`']+");

    @Override public PsiReference[] getReferencesByElement(PsiElement element, ProcessingContext context) {
        if (!element.isValid()) return PsiReference.EMPTY_ARRAY;
        var text = element.getText();
        if (text == null || text.isEmpty()) return PsiReference.EMPTY_ARRAY;
        var matcher = LINK.matcher(text);
        var links = new ArrayList<PsiReference>();
        while (matcher.find()) {
            ProgressManager.checkCanceled();
            if (matcher.end() - matcher.start() > 4096) continue;
            int start = matcher.start();
            int end = matcher.end();
            int parens = 0, brackets = 0;
            for (int i = start; i < end; i++) {
                switch (text.charAt(i)) {
                    case '(' -> parens++;
                    case ')' -> parens--;
                    case '[' -> brackets++;
                    case ']' -> brackets--;
                }
            }
            while (end > start) {
                char last = text.charAt(end - 1);
                if (last == ')' && parens < 0) parens++;
                else if (last == ']' && brackets < 0) brackets++;
                else if (".,;!:?".indexOf(last) < 0) break;
                end--;
            }
            if (WebReference.isNavigableUrl(text.substring(start, end)))
                links.add(new WebReference(element, new TextRange(start, end)));
        }
        return links.isEmpty() ? PsiReference.EMPTY_ARRAY : links.toArray(PsiReference.EMPTY_ARRAY);
    }

    @Override public boolean acceptsTarget(PsiElement target) { return false; }
}
