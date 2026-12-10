package com.intellij.ui.components;

import java.awt.Desktop;
import java.awt.event.ActionListener;
import java.io.IOException;
import java.net.URI;
import javax.swing.Icon;

public final class BrowserLink extends ActionLink {
    private final String url;

    public BrowserLink(Icon icon, String label, String tooltip, String url) {
        super(label, (ActionListener) null);
        this.url = url;
        setIcon(icon);
        setToolTipText(tooltip == null ? url : tooltip);
        URI destination = URI.create(url);
        boolean canBrowse = Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)
                && ("https".equalsIgnoreCase(destination.getScheme()) || "http".equalsIgnoreCase(destination.getScheme()));
        setEnabled(canBrowse);
        if (canBrowse) addActionListener(event -> {
            try {
                Desktop.getDesktop().browse(destination);
            } catch (IOException error) {
                throw new IllegalStateException("Cannot open link", error);
            }
        });
    }

    public BrowserLink(String url) { this(url, url); }
    public BrowserLink(String label, String url) { this(null, label, null, url); }
    public BrowserLink(Icon icon, String tooltip, String url) { this(icon, null, tooltip, url); }
    public String getUrl() { return url; }
}
