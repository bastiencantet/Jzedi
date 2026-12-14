package com.intellij.icons;

import com.intellij.ui.JBColor;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import javax.swing.Icon;

enum StockIcon implements Icon {
    SORT, DOWNLOAD, UPLOAD, EDIT, PIN, PREVIEW, SELECT_ALL, BACK, FORWARD, FIRST, LAST, UNLOCKED,
    DEBUG(0x208a3c, 0x57965c), RERUN(0x208a3c, 0x57965c), RESUME(0x208a3c, 0x57965c),
    KILL(0xdb3b4b, 0xdb5c5c), INVALID_BREAKPOINT(14, 0x6c707e, 0xced0d6, null),
    INFORMATION_DIALOG(28, 0x4682fa, 0x548af7, null), WARNING_DIALOG(28, 0xffaf0f, 0xf2c55c, null),
    ERROR_DIALOG(28, 0xe55765, 0xdb5c5c, null), QUESTION_DIALOG(28, 0x4682fa, 0x548af7, null),
    SUCCESS_DIALOG(28, 0x55a76a, 0x57965c, null),
    ORACLE(16, 0xf80000, 0xf80000, "OR"), POSTGRESQL(16, 0x389fd6, 0x3592c4, "PG"),
    MYSQL(16, 0x389fd6, 0x00afff, "MY"), SQLITE(16, 0x003b57, 0x0f80cc, "SQ");

    private final int size;
    private final Color light;
    private final Color dark;
    private final String label;

    StockIcon() { this(0x6c707e, 0xced0d6); }
    StockIcon(int light, int dark) { this(16, light, dark, null); }

    StockIcon(int size, int light, int dark, String label) {
        this.size = size;
        this.light = new Color(light);
        this.dark = new Color(dark);
        this.label = label;
    }

    @Override public int getIconWidth() { return size; }
    @Override public int getIconHeight() { return size; }

    @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
        var g = graphics.create(x, y, size, size);
        try {
            g.setColor(JBColor.isBright() ? light : dark);
            switch (this) {
                case SORT -> {
                    g.drawString("A", 1, 8);
                    g.drawString("Z", 1, 15);
                    g.drawLine(12, 3, 12, 12);
                    g.drawPolyline(new int[]{10, 12, 14}, new int[]{10, 12, 10}, 3);
                }
                case DOWNLOAD, UPLOAD -> {
                    boolean down = this == DOWNLOAD;
                    g.drawPolyline(new int[]{2, 2, 13, 13}, new int[]{10, 13, 13, 10}, 4);
                    g.drawLine(8, 2, 8, 9);
                    g.drawPolyline(new int[]{5, 8, 11}, down ? new int[]{6, 9, 6} : new int[]{5, 2, 5}, 3);
                }
                case EDIT -> {
                    g.drawPolygon(new int[]{3, 4, 11, 13, 6}, new int[]{13, 9, 2, 4, 12}, 5);
                    g.drawLine(9, 4, 11, 6);
                }
                case PIN -> {
                    g.drawPolyline(new int[]{5, 11, 10, 10, 12, 4, 6, 6, 5},
                            new int[]{3, 3, 5, 7, 9, 9, 7, 5, 3}, 9);
                    g.drawLine(8, 9, 8, 14);
                }
                case PREVIEW -> {
                    g.drawOval(1, 4, 13, 7);
                    g.fillOval(6, 6, 4, 4);
                }
                case SELECT_ALL -> {
                    g.drawRect(2, 2, 11, 11);
                    g.drawPolyline(new int[]{4, 4, 11}, new int[]{6, 4, 4}, 3);
                    g.drawPolyline(new int[]{11, 11, 4}, new int[]{9, 11, 11}, 3);
                }
                case BACK, FORWARD -> {
                    boolean back = this == BACK;
                    int tip = back ? 3 : 12;
                    int shoulder = back ? 7 : 8;
                    g.drawLine(3, 8, 12, 8);
                    g.drawPolyline(new int[]{shoulder, tip, shoulder}, new int[]{4, 8, 12}, 3);
                }
                case FIRST, LAST -> {
                    boolean first = this == FIRST;
                    int bar = first ? 3 : 12;
                    g.drawLine(bar, 3, bar, 12);
                    g.fillPolygon(first ? new int[]{11, 6, 11} : new int[]{4, 9, 4}, new int[]{4, 8, 12}, 3);
                }
                case UNLOCKED -> {
                    g.drawRect(4, 7, 8, 6);
                    g.drawArc(6, 2, 5, 7, 0, 180);
                    g.drawLine(6, 5, 6, 7);
                    g.drawLine(8, 9, 8, 11);
                }
                case DEBUG -> {
                    g.drawOval(5, 5, 6, 7);
                    g.drawArc(6, 3, 4, 4, 0, 180);
                    for (int dy = 6; dy <= 10; dy += 2) {
                        g.drawLine(3, dy, 5, dy);
                        g.drawLine(11, dy, 13, dy);
                    }
                }
                case RERUN -> {
                    g.drawArc(2, 2, 11, 11, 50, 280);
                    g.drawPolyline(new int[]{9, 12, 12}, new int[]{3, 4, 1}, 3);
                    g.fillPolygon(new int[]{6, 10, 6}, new int[]{5, 8, 11}, 3);
                }
                case RESUME -> {
                    g.fillPolygon(new int[]{4, 12, 4}, new int[]{3, 8, 13}, 3);
                    g.drawLine(13, 4, 13, 12);
                }
                case KILL -> {
                    g.drawRoundRect(2, 2, 11, 11, 3, 3);
                    g.drawLine(5, 5, 10, 10);
                    g.drawLine(10, 5, 5, 10);
                }
                case INVALID_BREAKPOINT -> {
                    g.drawOval(1, 1, 11, 11);
                    g.drawLine(4, 4, 9, 9);
                    g.drawLine(9, 4, 4, 9);
                }
                case INFORMATION_DIALOG, WARNING_DIALOG, ERROR_DIALOG, QUESTION_DIALOG, SUCCESS_DIALOG ->
                        paintDialog(g);
                case ORACLE, POSTGRESQL, MYSQL, SQLITE -> paintProvider(g);
            }
        } finally {
            g.dispose();
        }
    }

    private void paintDialog(Graphics g) {
        if (this == WARNING_DIALOG) {
            g.fillPolygon(new int[]{14, 26, 2}, new int[]{2, 23, 23}, 3);
            g.setColor(new Color(0x2b2d30));
        } else {
            g.fillOval(2, 2, 24, 24);
            g.setColor(Color.WHITE);
        }
        switch (this) {
            case INFORMATION_DIALOG -> {
                g.fillRect(13, 8, 2, 2);
                g.fillRect(13, 12, 2, 8);
            }
            case WARNING_DIALOG -> {
                g.fillRect(13, 9, 2, 7);
                g.fillRect(13, 18, 2, 2);
            }
            case ERROR_DIALOG -> {
                g.drawLine(9, 9, 18, 18);
                g.drawLine(18, 9, 9, 18);
            }
            case QUESTION_DIALOG -> {
                g.drawArc(10, 7, 8, 8, -90, 275);
                g.drawLine(14, 15, 14, 16);
                g.fillRect(13, 19, 2, 2);
            }
            case SUCCESS_DIALOG ->
                    g.drawPolyline(new int[]{8, 12, 20}, new int[]{14, 18, 10}, 3);
            default -> throw new AssertionError(this);
        }
    }

    private void paintProvider(Graphics g) {
        g.drawRoundRect(1, 2, 13, 11, 4, 4);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 8));
        g.drawString(label, (size - g.getFontMetrics().stringWidth(label)) / 2, 11);
    }
}
