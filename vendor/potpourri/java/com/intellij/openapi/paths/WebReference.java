package com.intellij.openapi.paths;

import com.intellij.ide.BrowserUtil;
import com.intellij.model.psi.PsiExternalReferenceHost;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.ContributedReferenceHost;
import com.intellij.psi.HintedReferenceHost;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReferenceBase;
import com.intellij.psi.impl.FakePsiElement;
import java.net.URI;
import java.util.Objects;

/** Soft navigation to a URL. Resolving a reference never opens the destination. */
public class WebReference extends PsiReferenceBase<PsiElement> {
    private final String url;
    private boolean highlight = true;

    public WebReference(PsiElement element) { this(element, (String) null); }
    public WebReference(PsiElement element, String url) { super(element, true); this.url = url; }
    public WebReference(PsiElement element, TextRange range) { this(element, range, null); }
    public WebReference(PsiElement element, TextRange range, String url) {
        super(element, Objects.requireNonNull(range), true);
        this.url = url;
    }

    public boolean getHighlight() { return highlight; }
    public void setHighlight(boolean value) { highlight = value; }
    public boolean isHttpRequestTarget() { return true; }
    public String getUrl() { return url == null ? getValue() : url; }

    public static boolean isWebReferenceWorthy(PsiElement element) {
        return element instanceof HintedReferenceHost || element instanceof ContributedReferenceHost
                || element instanceof PsiExternalReferenceHost;
    }

    public static boolean isNavigableUrl(String text) {
        if (text == null || text.length() > 4096) return false;
        try {
            var uri = URI.create(text);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getRawUserInfo() == null && uri.getPort() <= 65535;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    @Override public PsiElement resolve() {
        if (!myElement.isValid()) return null;
        return new FakePsiElement() {
            @Override public PsiElement getParent() { return myElement; }
            @Override public String getName() { return getUrl(); }
            @Override public boolean canNavigate() { return isValid() && isNavigableUrl(getUrl()); }
            @Override public void navigate(boolean requestFocus) {
                if (!canNavigate()) throw new IllegalStateException("Invalid web navigation target");
                BrowserUtil.browse(getUrl());
            }
            @Override public TextRange getTextRange() {
                var parent = myElement.getTextRange();
                var range = getRangeInElement();
                return parent == null ? range : range.shiftRight(parent.getStartOffset());
            }
        };
    }
}
