package com.intellij.lang.annotation;

import java.text.MessageFormat;
import java.util.Objects;
import java.util.function.Supplier;
import org.jdom.Element;

public final class HighlightSeverity implements Comparable<HighlightSeverity> {
    public static final HighlightSeverity INFORMATION = severity("INFORMATION", 10, "information", "information entries");
    public static final HighlightSeverity TEXT_ATTRIBUTES = severity("TEXT ATTRIBUTES", 11, "text attributes", "text attributes");
    public static final HighlightSeverity GENERIC_SERVER_ERROR_OR_WARNING = severity("SERVER PROBLEM", 100, "server problem", "server problems");
    public static final HighlightSeverity INFO = severity("INFO", 200, "info", "information entries");
    public static final HighlightSeverity WEAK_WARNING = severity("WEAK WARNING", 200, "weak warning", "weak warnings");
    public static final HighlightSeverity WARNING = severity("WARNING", 300, "warning", "warnings");
    public static final HighlightSeverity ERROR = severity("ERROR", 400, "error", "errors");
    public static final HighlightSeverity[] DEFAULT_SEVERITIES = {
            INFORMATION, TEXT_ATTRIBUTES, GENERIC_SERVER_ERROR_OR_WARNING, INFO, WEAK_WARNING, WARNING, ERROR
    };

    public final String myName;
    public final int myVal;
    private final Supplier<String> displayName;
    private final Supplier<String> capitalizedName;
    private final Supplier<String> countMessage;

    public HighlightSeverity(String name, int value, Supplier<String> displayName, Supplier<String> capitalizedName,
                             Supplier<String> countMessage) {
        myName = Objects.requireNonNull(name);
        myVal = value;
        this.displayName = Objects.requireNonNull(displayName);
        this.capitalizedName = Objects.requireNonNull(capitalizedName);
        this.countMessage = Objects.requireNonNull(countMessage);
    }

    public HighlightSeverity(String name, int value) { this(name, value, () -> name, () -> name, () -> "{0} " + name); }
    public HighlightSeverity(Element element) { this(readField(element, "myName"), Integer.parseInt(readField(element, "myVal"))); }

    private static HighlightSeverity severity(String name, int value, String label, String plural) {
        var capitalized = Character.toUpperCase(label.charAt(0)) + label.substring(1);
        return new HighlightSeverity(name, value, () -> label, () -> capitalized,
                () -> "{0} {0,choice,1#" + label + "|1<" + plural + "}");
    }

    private static String readField(Element element, String name) {
        for (var option : element.getChildren("option")) {
            if (name.equals(option.getAttributeValue("name"))) return Objects.requireNonNull(option.getAttributeValue("value"));
        }
        throw new IllegalArgumentException("Missing severity field " + name);
    }

    public void writeExternal(Element element) {
        element.addContent(new Element("option").setAttribute("name", "myName").setAttribute("value", myName));
        element.addContent(new Element("option").setAttribute("name", "myVal").setAttribute("value", Integer.toString(myVal)));
    }

    public String getName() { return myName; }
    public String getDisplayName() { return displayName.get(); }
    public String getDisplayCapitalizedName() { return capitalizedName.get(); }
    public String getCountMessage(int count) { return MessageFormat.format(countMessage.get(), count); }
    @Override public int compareTo(HighlightSeverity other) { return Integer.compare(myVal, other.myVal); }
    @Override public boolean equals(Object other) {
        return other instanceof HighlightSeverity severity && myVal == severity.myVal && myName.equals(severity.myName);
    }
    @Override public int hashCode() { return Objects.hash(myName, myVal); }
    @Override public String toString() { return myName; }
}
