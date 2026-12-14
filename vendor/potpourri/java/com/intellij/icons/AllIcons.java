package com.intellij.icons;

import com.intellij.ui.JBColor;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import javax.swing.Icon;
import javax.swing.UIManager;

public final class AllIcons {
    public static final class Nodes {
        public static final Icon Deploy = new UpArrow();
        public static final Icon Undeploy = new Glyph("↓");
        public static final Icon ErrorMark = UIManager.getIcon("OptionPane.errorIcon");
        public static final Icon WarningMark = UIManager.getIcon("OptionPane.warningIcon");
        public static final Icon Console = new Glyph(">_");
        public static final Icon SortBySeverity = new Glyph("↧");
        public static final Icon Unknown = UIManager.getIcon("OptionPane.questionIcon");
    }

    public static final class RunConfigurations {
        public static final Icon InvalidConfigurationLayer = new InvalidConfigurationMark();
        public static final Icon TestIgnored = new Glyph("–");
        public static final Icon TestPaused = new PauseMark();
        public static final class TestState {
            public static final Icon Run = Actions.Execute;
        }
    }

    public static final class Actions {
        public static final Icon Download = StockIcon.DOWNLOAD;
        public static final Icon Upload = StockIcon.UPLOAD;
        public static final Icon EditSource = StockIcon.EDIT;
        public static final Icon StartDebugger = StockIcon.DEBUG;
        public static final Icon Preview = StockIcon.PREVIEW;
        public static final Icon Rerun = StockIcon.RERUN;
        public static final Icon Resume = StockIcon.RESUME;
        public static final Icon Selectall = StockIcon.SELECT_ALL;
        public static final Icon Back = StockIcon.BACK;
        public static final Icon Forward = StockIcon.FORWARD;
        public static final Icon Play_first = StockIcon.FIRST;
        public static final Icon Play_last = StockIcon.LAST;
        public static final Icon Diff = new Glyph("⇄");
        public static final Icon More = new Ellipsis(false);
        public static final Icon MoreHorizontal = new Ellipsis(true);
        public static final Icon GC = new Glyph("×");
        public static final Icon Cancel = GC;
        public static final Icon CloseHovered = GC;
        public static final Icon Commit = new Glyph("✓");
        public static final Icon Help = new Glyph("?");
        public static final Icon Edit = new Glyph("✎");
        public static final Icon Find = new Glyph("⌕");
        public static final Icon Copy = new Glyph("⧉");
        public static final Icon Expandall = new TreeExpansion(true);
        public static final Icon Collapseall = new TreeExpansion(false);
        public static final Icon Unselectall = new Glyph("☐");
        public static final Icon ChangeView = new Glyph("⇄");
        public static final Icon Execute = new Glyph("▶");
        public static final Icon RunAll = new Glyph("⏩");
        public static final Icon Play_back = new Glyph("◀");
        public static final Icon Play_forward = Execute;
        public static final Icon Restart = new Glyph("↻");
        public static final Icon Refresh = Restart;
        public static final Icon IntentionBulb = new Glyph("💡");
        public static final Icon IntentionBulbGrey = StatusMark.HINT;
        public static final Icon Checked = StatusMark.CHECKED;
        public static final Icon QuickfixBulb = IntentionBulb;
        public static final Icon Highlighting = new Glyph("▰");
        public static final Icon Rollback = new Glyph("↶");
        public static final Icon Suspend = new Glyph("■");
    }

    public static final class General {
        public static final Icon Pin_tab = StockIcon.PIN;
        public static final Icon InformationDialog = StockIcon.INFORMATION_DIALOG;
        public static final Icon WarningDialog = StockIcon.WARNING_DIALOG;
        public static final Icon ErrorDialog = StockIcon.ERROR_DIALOG;
        public static final Icon QuestionDialog = StockIcon.QUESTION_DIALOG;
        public static final Icon SuccessDialog = StockIcon.SUCCESS_DIALOG;
        public static final Icon Warning = Nodes.WarningMark;
        public static final Icon ShowInfos = StatusMark.INFORMATION;
        public static final Icon ShowWarning = StatusMark.WARNING;
        public static final Icon InspectionsOK = StatusMark.SUCCESS;
        public static final Icon Error = Nodes.ErrorMark;
        public static final Icon Filter = new Glyph("⏷");
        public static final Icon GearPlain = new Glyph("⚙");
        public static final Icon Settings = GearPlain;
        public static final Icon Add = new Glyph("+");
        public static final Icon Remove = new Glyph("−");
        public static final Icon Information = new Glyph("ℹ");
        public static final Icon InspectionsEye = new Glyph("◉");
        public static final Icon Locate = new Glyph("⌖");
        public static final Icon Beta = new Glyph("β");
        public static final Icon ChevronDown = new Glyph("⌄");
    }

    public static final class FileTypes {
        public static final Icon Java = new Glyph("J");
        public static final Icon JavaScript = new Glyph("JS");
        public static final Icon Json = new Glyph("{}");
    }

    public static final class Gutter {
        public static final Icon Unique = new Glyph("◆");
        public static final Icon OverridingMethod = new Glyph("⇡");
        public static final Icon OverridenMethod = new Glyph("⇣");
    }

    public static final class Webreferences {
        public static final Icon Openapi = new Glyph("◇");
    }

    public static final class Debugger {
        public static final Icon KillProcess = StockIcon.KILL;
        public static final Icon Db_invalid_breakpoint = StockIcon.INVALID_BREAKPOINT;
        public static final Icon ThreadRunning = Actions.Execute;
        public static final Icon Console = Nodes.Console;
        public static final Icon Db_db_object = new Glyph("▤");
    }

    public static final class Ide {
        public static final Icon Readwrite = StockIcon.UNLOCKED;
        public static final Icon Readonly = new Glyph("🔒");
        public static final Icon FatalErrorRead = StatusMark.ERROR;
        public static final Icon External_link_arrow = new Glyph("↗");
        public static final Icon ErrorPoint = new Dot(new Color(0xc75450));
        public static final Icon WarningPoint = new Dot(new Color(0xd7a333));
    }

    public static final class ObjectBrowser {
        public static final Icon Sorted = StockIcon.SORT;
    }

    public static final class Providers {
        public static final Icon Oracle = StockIcon.ORACLE;
        public static final Icon Postgresql = StockIcon.POSTGRESQL;
        public static final Icon Mysql = StockIcon.MYSQL;
        public static final Icon Sqlite = StockIcon.SQLITE;
    }

    private enum StatusMark implements Icon {
        INFORMATION, ERROR, WARNING, SUCCESS, HINT, CHECKED;

        private static final Color LIGHT_OUTLINE = new Color(0x6c707e);
        private static final Color DARK_OUTLINE = new Color(0xced0d6);
        private static final Color LIGHT_SUCCESS = new Color(0x55a76a);
        private static final Color DARK_SUCCESS = new Color(0x57965c);

        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            var painter = graphics.create(x, y, 16, 16);
            try {
                boolean bright = JBColor.isBright();
                painter.setColor(this == SUCCESS
                        ? (bright ? LIGHT_SUCCESS : DARK_SUCCESS)
                        : (bright ? LIGHT_OUTLINE : DARK_OUTLINE));
                switch (this) {
                    case INFORMATION -> {
                        painter.drawOval(2, 2, 11, 11);
                        painter.drawLine(8, 5, 8, 5);
                        painter.drawLine(8, 7, 8, 10);
                    }
                    case ERROR -> {
                        painter.drawOval(2, 2, 11, 11);
                        paintExclamation(painter);
                    }
                    case WARNING -> {
                        painter.drawPolygon(new int[]{8, 14, 2}, new int[]{2, 13, 13}, 3);
                        paintExclamation(painter);
                    }
                    case HINT -> {
                        painter.drawArc(4, 2, 7, 7, -45, 270);
                        painter.drawPolyline(new int[]{5, 6, 9, 10}, new int[]{8, 10, 10, 8}, 4);
                        painter.drawLine(7, 12, 8, 12);
                    }
                    case CHECKED, SUCCESS ->
                            painter.drawPolyline(new int[]{3, 6, 12}, new int[]{7, 10, 4}, 3);
                }
            } finally {
                painter.dispose();
            }
        }

        private static void paintExclamation(Graphics painter) {
            painter.drawLine(8, 5, 8, 8);
            painter.drawLine(8, 10, 8, 10);
        }
    }

    private record PauseMark() implements Icon {
        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            var painter = graphics.create();
            try {
                painter.setColor(foreground(component));
                painter.fillRect(x + 5, y + 4, 2, 8);
                painter.fillRect(x + 9, y + 4, 2, 8);
            } finally {
                painter.dispose();
            }
        }
    }

    private record Dot(Color color) implements Icon {
        @Override public int getIconWidth() { return 6; }
        @Override public int getIconHeight() { return 6; }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            var painter = graphics.create();
            try {
                painter.setColor(color);
                painter.fillOval(x, y, 6, 6);
            } finally {
                painter.dispose();
            }
        }
    }

    public static final class Graph {
        public static final Icon Layout = new Glyph("▦");
    }

    private static Color foreground(Component component) {
        Color color = component == null ? UIManager.getColor("Label.foreground") : component.getForeground();
        return color == null ? Color.GRAY : color;
    }

    private record TreeExpansion(boolean expand) implements Icon {
        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            var painter = graphics.create();
            try {
                painter.setColor(foreground(component));
                painter.drawLine(x + 5, y + 3, x + 12, y + 3);
                painter.drawLine(x + 12, y + 3, x + 12, y + 10);
                painter.drawRect(x + 3, y + 5, 7, 7);
                painter.drawLine(x + 5, y + 8, x + 8, y + 8);
                if (expand) painter.drawLine(x + 6, y + 7, x + 6, y + 9);
            } finally {
                painter.dispose();
            }
        }
    }

    private record InvalidConfigurationMark() implements Icon {
        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            var painter = graphics.create();
            try {
                painter.setColor(new Color(0xc75450));
                painter.drawLine(x + 10, y + 1, x + 14, y + 5);
                painter.drawLine(x + 14, y + 1, x + 10, y + 5);
            } finally {
                painter.dispose();
            }
        }
    }

    private record Glyph(String text) implements Icon {
        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            var painter = graphics.create();
            try {
                painter.setColor(foreground(component));
                painter.setFont(painter.getFont().deriveFont(11f));
                var metrics = painter.getFontMetrics();
                painter.drawString(text, x + (16 - metrics.stringWidth(text)) / 2, y + 12);
            } finally {
                painter.dispose();
            }
        }
    }

    private record UpArrow() implements Icon {
        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            var painter = graphics.create(x, y, 16, 16);
            try {
                painter.setColor(foreground(component));
                painter.drawLine(8, 3, 8, 11);
                painter.drawLine(4, 7, 8, 3);
                painter.drawLine(8, 3, 12, 7);
                painter.drawLine(3, 13, 13, 13);
            } finally {
                painter.dispose();
            }
        }
    }

    private record Ellipsis(boolean horizontal) implements Icon {
        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }

        @Override public void paintIcon(Component component, Graphics graphics, int x, int y) {
            var painter = graphics.create();
            try {
                painter.setColor(foreground(component));
                for (int offset = 3; offset <= 11; offset += 4) {
                    painter.fillOval(x + (horizontal ? offset : 7), y + (horizontal ? 7 : offset), 2, 2);
                }
            } finally {
                painter.dispose();
            }
        }
    }
}
