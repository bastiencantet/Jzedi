package com.intellij.ui;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;

public final class HelpIdAwareLinkListener implements HyperlinkListener {
    private static final HelpIdAwareLinkListener INSTANCE = new HelpIdAwareLinkListener();
    private static final String HELP = "helpInstance:";

    private HelpIdAwareLinkListener() {}

    public static HelpIdAwareLinkListener getInstance() { return INSTANCE; }

    @Override public void hyperlinkUpdate(HyperlinkEvent event) {
        if (event.getEventType() != HyperlinkEvent.EventType.ACTIVATED) return;
        URI destination;
        try {
            String description = event.getDescription() == null ? "" : event.getDescription().strip();
            if (description.startsWith(HELP) && description.length() > HELP.length()) {
                String topic = URLEncoder.encode(description.substring(HELP.length()).strip(), StandardCharsets.UTF_8);
                destination = URI.create("https://www.jetbrains.com/help/idea?" + topic);
            } else if (event.getURL() != null) {
                destination = event.getURL().toURI();
            } else return;
        } catch (URISyntaxException error) {
            throw new IllegalArgumentException("Invalid link", error);
        }
        String scheme = destination.getScheme();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))
            throw new IllegalArgumentException("Unsupported link scheme");
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
            throw new IllegalStateException("Browser unavailable");
        try {
            Desktop.getDesktop().browse(destination);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot open link", error);
        }
    }
}
