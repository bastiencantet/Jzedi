package com.intellij.openapi.options;

public class ConfigurationException extends Exception {
    private final String title;
    private Configurable originator;

    public ConfigurationException(String message) { this(message, getDefaultTitle()); }
    public ConfigurationException(String message, String title) { this(message, null, title); }
    public ConfigurationException(String message, Throwable cause, String title) {
        super(message, cause);
        this.title = title;
    }

    public String getTitle() { return title; }
    public static String getDefaultTitle() { return "Configuration error"; }
    public Configurable getOriginator() { return originator; }
    public void setOriginator(Configurable configurable) { originator = configurable; }
}
