package com.intellij.ui;

import java.awt.*;
import java.awt.geom.Path2D;
import javax.swing.*;

public class CommonActionsPanel extends JPanel {
    public enum Buttons {
        UP, DOWN, ADD, REMOVE;

        private final Icon icon = new Icon() {
            public int getIconWidth() { return 16; }
            public int getIconHeight() { return 16; }
            public void paintIcon(Component component, Graphics graphics, int x, int y) {
                Graphics2D g = (Graphics2D)graphics.create();
                try {
                    g.translate(x, y);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setColor(component == null ? UIManager.getColor("Label.foreground") : component.getForeground());
                    g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    if (Buttons.this == UP || Buttons.this == DOWN) {
                        if (Buttons.this == DOWN) g.rotate(Math.PI, 8, 8);
                        var path = new Path2D.Float();
                        path.moveTo(3, 10.5);
                        path.lineTo(8, 5.5);
                        path.lineTo(13, 10.5);
                        g.draw(path);
                    } else {
                        g.drawLine(3, 8, 13, 8);
                        if (Buttons.this == ADD) g.drawLine(8, 3, 8, 13);
                    }
                } finally { g.dispose(); }
            }
        };
        public Icon getIcon() { return icon; }
    }
}
