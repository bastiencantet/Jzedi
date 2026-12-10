package com.intellij.openapi.editor.markup;

import java.awt.Color;

public class TextAttributes implements Cloneable {
    private Color foreground, background, effect, stripe;
    private EffectType type;
    private int font;

    public TextAttributes() {}
    public TextAttributes(Color foreground, Color background, Color effect, EffectType type, int font) {
        this.foreground = foreground;
        this.background = background;
        this.effect = effect;
        this.type = type;
        this.font = font;
    }

    public Color getForegroundColor() { return foreground; }
    public void setForegroundColor(Color value) { foreground = value; }
    public Color getBackgroundColor() { return background; }
    public void setBackgroundColor(Color value) { background = value; }
    public Color getEffectColor() { return effect; }
    public void setEffectColor(Color value) { effect = value; }
    public EffectType getEffectType() { return type; }
    public void setEffectType(EffectType value) { type = value; }
    public Color getErrorStripeColor() { return stripe; }
    public void setErrorStripeColor(Color value) { stripe = value; }
    public int getFontType() { return font; }
    public void setFontType(int value) { font = value; }
    @Override public TextAttributes clone() {
        try { return (TextAttributes)super.clone(); }
        catch (CloneNotSupportedException impossible) { throw new AssertionError(impossible); }
    }
}
