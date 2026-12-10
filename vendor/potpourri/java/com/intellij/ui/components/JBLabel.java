package com.intellij.ui.components;

import com.intellij.ui.AnchorableComponent;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.LayoutManager;
import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.net.URISyntaxException;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.border.Border;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.html.HTMLDocument;

public class JBLabel extends JLabel implements AnchorableComponent {
    private JComponent anchor;
    private JEditorPane editorPane;
    private JLabel iconLabel;
    private LayoutManager labelLayout;
    private boolean allowAutoWrapping;

    private final PropertyChangeListener updateCopyableLabel = event -> {
        switch (event.getPropertyName()) {
            case "text" -> updateEditorText();
            case "font" -> editorPane.setFont(getFont());
            case "foreground" -> editorPane.setForeground(getForeground());
            case "enabled" -> {
                editorPane.setEnabled(isEnabled());
                iconLabel.setEnabled(isEnabled());
            }
            case "ToolTipText" -> editorPane.setToolTipText(getToolTipText());
            case "focusable" -> editorPane.setFocusable(isFocusable());
            case "icon" -> {
                iconLabel.setIcon(getIcon());
                iconLabel.setVisible(getIcon() != null || getDisabledIcon() != null);
            }
            case "disabledIcon" -> {
                iconLabel.setDisabledIcon((Icon) event.getNewValue());
                iconLabel.setVisible(getIcon() != null || event.getNewValue() != null);
            }
            case "iconTextGap", "horizontalTextPosition", "componentOrientation" -> updateCopyableLayout();
        }
    };

    public JBLabel() {}

    public JBLabel(String text) {
        super(text);
    }

    public JBLabel(Icon icon) {
        super(icon);
    }

    public JBLabel(String text, int horizontalAlignment) {
        super(text, horizontalAlignment);
    }

    public JBLabel(Icon icon, int horizontalAlignment) {
        super(icon, horizontalAlignment);
    }

    public JBLabel(String text, Icon icon, int horizontalAlignment) {
        super(text, icon, horizontalAlignment);
    }

    @Override
    public JComponent getAnchor() {
        return anchor;
    }

    @Override
    public void setAnchor(JComponent component) {
        anchor = component;
        revalidate();
    }

    @Override
    public Dimension getPreferredSize() {
        if (anchor != null && anchor != this) return anchor.getPreferredSize();
        if (editorPane != null && !isPreferredSizeSet()) return getLayout().preferredLayoutSize(this);
        return super.getPreferredSize();
    }

    @Override
    public Dimension getMinimumSize() {
        if (anchor != null && anchor != this) return anchor.getMinimumSize();
        if (editorPane != null && !isMinimumSizeSet()) return getLayout().minimumLayoutSize(this);
        return super.getMinimumSize();
    }

    @Override
    public Dimension getMaximumSize() {
        if (anchor != null && anchor != this) return anchor.getMaximumSize();
        if (editorPane != null && !isMaximumSizeSet()) return getLayout().maximumLayoutSize(this);
        return super.getMaximumSize();
    }

    @Override
    public BorderLayout getLayout() {
        return (BorderLayout) super.getLayout();
    }

    public JBLabel setCopyable(boolean copyable) {
        if (copyable == (editorPane != null)) return this;
        if (copyable) {
            labelLayout = super.getLayout();
            editorPane = new JEditorPane("text/html", "");
            editorPane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
            editorPane.setEditable(false);
            editorPane.setOpaque(false);
            editorPane.setBorder(null);
            editorPane.setFont(getFont());
            editorPane.setForeground(getForeground());
            editorPane.setEnabled(isEnabled());
            editorPane.setToolTipText(getToolTipText());
            editorPane.addHyperlinkListener(createHyperlinkListener());
            iconLabel = new JLabel(getIcon());
            iconLabel.setDisabledIcon(getDisabledIcon());
            iconLabel.setEnabled(isEnabled());
            iconLabel.setVisible(getIcon() != null || getDisabledIcon() != null);
            updateEditorText();
            updateCopyableLayout();
            addPropertyChangeListener(updateCopyableLabel);
        } else {
            removePropertyChangeListener(updateCopyableLabel);
            remove(editorPane);
            remove(iconLabel);
            editorPane = null;
            iconLabel = null;
            setLayout(labelLayout);
            labelLayout = null;
        }
        revalidate();
        repaint();
        return this;
    }

    public JEditorPane getEditorPane() {
        return editorPane;
    }

    public JBLabel setAllowAutoWrapping(boolean allow) {
        if (allowAutoWrapping != allow) {
            allowAutoWrapping = allow;
            if (editorPane != null) updateEditorText();
        }
        return this;
    }

    public boolean isAllowAutoWrapping() {
        return allowAutoWrapping;
    }

    public void setIconWithAlignment(Icon icon, int horizontalAlignment, int verticalAlignment) {
        setIcon(icon);
        if (iconLabel != null) {
            iconLabel.setHorizontalAlignment(horizontalAlignment);
            iconLabel.setVerticalAlignment(verticalAlignment);
        }
    }

    private void updateEditorText() {
        HTMLDocument document = (HTMLDocument) editorPane.getEditorKit().createDefaultDocument();
        document.getStyleSheet().addRule("body, p { margin: 0; white-space: "
                + (allowAutoWrapping ? "normal" : "nowrap") + "; }");
        editorPane.setDocument(document);
        String text = getText();
        if (text == null) text = "";
        if (!BasicHTML.isHTMLString(text)) {
            text = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                    .replace("\r\n", "\n").replace("\r", "\n").replace("\n", "<br>");
        }
        editorPane.setText(text);
        editorPane.setCaretPosition(0);
    }

    private void updateCopyableLayout() {
        boolean leftToRight = getComponentOrientation().isLeftToRight();
        boolean iconOnRight = switch (getHorizontalTextPosition()) {
            case LEFT -> true;
            case LEADING -> leftToRight;
            case TRAILING -> !leftToRight;
            default -> !leftToRight;
        };
        setLayout(new BorderLayout(getIconTextGap(), 0));
        add(iconLabel, iconOnRight ? BorderLayout.EAST : BorderLayout.WEST);
        add(editorPane, BorderLayout.CENTER);
    }

    protected HyperlinkListener createHyperlinkListener() {
        return event -> {
            if (event.getEventType() != HyperlinkEvent.EventType.ACTIVATED || event.getURL() == null
                    || !Desktop.isDesktopSupported()) return;
            Desktop desktop = Desktop.getDesktop();
            if (!desktop.isSupported(Desktop.Action.BROWSE)) return;
            try {
                desktop.browse(event.getURL().toURI());
            } catch (IOException | URISyntaxException ignored) {
                // A failed browser launch leaves the label usable.
            }
        };
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        if (editorPane == null) {
            super.paintComponent(graphics);
        } else if (isOpaque()) {
            Color previous = graphics.getColor();
            graphics.setColor(getBackground());
            graphics.fillRect(0, 0, getWidth(), getHeight());
            graphics.setColor(previous);
        }
    }

    public JBLabel withBorder(Border border) {
        setBorder(border);
        return this;
    }

    public JBLabel andTransparent() {
        setOpaque(false);
        return this;
    }

    public JBLabel andOpaque() {
        setOpaque(true);
        return this;
    }
}
