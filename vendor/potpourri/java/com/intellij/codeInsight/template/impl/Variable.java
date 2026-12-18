package com.intellij.codeInsight.template.impl;

import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.template.Expression;
import com.intellij.codeInsight.template.ExpressionContext;
import com.intellij.codeInsight.template.Result;
import java.util.Objects;
import java.util.regex.Pattern;

public class Variable implements Cloneable {
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z_0-9]*");
    private final String name;
    private Expression expression;
    private Expression fallback;
    private String expressionString;
    private String fallbackString;
    private boolean alwaysStop;
    private final boolean skipOnStart;

    public Variable(Variable source) {
        this(source.name, source.expression, source.fallback, source.alwaysStop, source.skipOnStart);
        expressionString = source.expressionString;
        fallbackString = source.fallbackString;
    }

    public Variable(String name, Expression expression, Expression fallback, boolean alwaysStop, boolean skipOnStart) {
        this.name = Objects.requireNonNull(name);
        this.expression = expression;
        this.fallback = fallback;
        this.alwaysStop = alwaysStop;
        this.skipOnStart = skipOnStart;
    }

    public Variable(String name, String expression, String fallback, boolean alwaysStop) {
        this(name, (Expression)null, null, alwaysStop, false);
        setExpressionString(expression);
        setDefaultValueString(fallback);
    }

    public String getExpressionString() { return expressionString; }
    public void setExpressionString(String value) { expressionString = value; expression = parse(value); }
    public Expression getExpression() { return expression; }
    public String getDefaultValueString() { return fallbackString; }
    public void setDefaultValueString(String value) { fallbackString = value; fallback = parse(value); }
    public Expression getDefaultValueExpression() { return fallback; }
    public String getName() { return name; }
    public boolean isAlwaysStopAt() { return alwaysStop; }
    public void setAlwaysStopAt(boolean value) { alwaysStop = value; }
    public boolean skipOnStart() { return skipOnStart; }
    @Override public Object clone() { return new Variable(this); }

    private static Expression parse(String source) {
        if (source == null || source.isBlank()) return null;
        var text = source.trim();
        if (text.startsWith("\"") && text.endsWith("\"") && text.length() >= 2) {
            var literal = new StringBuilder();
            for (int i = 1; i < text.length() - 1; i++) {
                char next = text.charAt(i);
                if (next == '\\' && i + 1 < text.length() - 1) {
                    next = switch (text.charAt(++i)) {
                        case 'n' -> '\n';
                        case 'r' -> '\r';
                        case 't' -> '\t';
                        default -> text.charAt(i);
                    };
                }
                literal.append(next);
            }
            return new ConstantNode(literal.toString());
        }
        if (NAME.matcher(text).matches()) {
            return new Expression() {
                @Override public Result calculateResult(ExpressionContext context) {
                    return context.getVariableValue(text);
                }
                @Override public LookupElement[] calculateLookupItems(ExpressionContext context) { return null; }
                @Override public boolean requiresCommittedPSI() { return false; }
            };
        }
        return null;
    }
}
