package com.intellij.patterns;

import com.intellij.openapi.progress.ProgressManager;
import java.util.Arrays;
import java.util.Collection;
import java.util.regex.Pattern;

public final class StringPattern extends ObjectPattern<String, StringPattern> {
    static final StringPattern STRING_PATTERN = new StringPattern();

    StringPattern() { super(String.class); }

    public StringPattern startsWith(String prefix) { return where("startsWith", (text, context) -> text.startsWith(prefix)); }
    public StringPattern endsWith(String suffix) { return where("endsWith", (text, context) -> text.endsWith(suffix)); }
    public StringPattern contains(String part) { return where("contains", (text, context) -> text.contains(part)); }
    public StringPattern longerThan(int length) { return where("longerThan", (text, context) -> text.length() > length); }
    public StringPattern shorterThan(int length) { return where("shorterThan", (text, context) -> text.length() < length); }
    public StringPattern withLength(int length) { return where("withLength", (text, context) -> text.length() == length); }

    @Override public StringPattern oneOf(String... values) { return oneOf(Arrays.asList(values)); }
    @Override public StringPattern oneOf(Collection<String> values) { return super.oneOf(values); }

    public StringPattern oneOfIgnoreCase(String... values) {
        var choices = values.clone();
        return where("oneOfIgnoreCase", (text, context) -> {
            for (String choice : choices) {
                if (text.equalsIgnoreCase(choice)) return true;
            }
            return false;
        });
    }

    public StringPattern matches(String regex) {
        var compiled = Pattern.compile(regex);
        return where("matches", (text, context) -> compiled.matcher(newBombedCharSequence(text)).matches());
    }

    public static CharSequence newBombedCharSequence(CharSequence text) {
        return new com.intellij.openapi.util.text.StringUtil.BombedCharSequence(text) {
            @Override protected void checkCanceled() { ProgressManager.checkCanceled(); }
        };
    }
}
