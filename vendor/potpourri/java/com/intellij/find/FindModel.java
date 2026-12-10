package com.intellij.find;

public class FindModel {
    private String query = "";
    private boolean sensitive, words, regex;
    private boolean forward = true;
    public String getStringToFind() { return query; }
    public void setStringToFind(String value) { query = java.util.Objects.requireNonNull(value); }
    public boolean isCaseSensitive() { return sensitive; }
    public void setCaseSensitive(boolean value) { sensitive = value; }
    public boolean isWholeWordsOnly() { return words; }
    public void setWholeWordsOnly(boolean value) { words = value; }
    public boolean isForward() { return forward; }
    public void setForward(boolean value) { forward = value; }
    public boolean isRegularExpressions() { return regex; }
    public void setRegularExpressions(boolean value) { regex = value; }
}
