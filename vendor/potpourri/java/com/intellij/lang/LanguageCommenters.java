package com.intellij.lang;

public final class LanguageCommenters {
    public static final LanguageCommenters INSTANCE = new LanguageCommenters();
    private record Syntax(String line, String open, String close) implements Commenter {
        public String getLineCommentPrefix() { return line; }
        public String getBlockCommentPrefix() { return open; }
        public String getBlockCommentSuffix() { return close; }
    }
    private static final Commenter SLASH = new Syntax("//", "/*", "*/");
    private static final Commenter HASH = new Syntax("#", null, null);
    private static final Commenter MARKUP = new Syntax(null, "<!--", "-->");
    private static final Commenter STYLE = new Syntax(null, "/*", "*/");

    public Object forLanguage(Language language) {
        return switch (language.getID()) {
            case "JAVA", "kotlin", "JavaScript", "TypeScript", "Rust" -> SLASH;
            case "Python", "yaml" -> HASH;
            case "XML", "HTML" -> MARKUP;
            case "CSS" -> STYLE;
            default -> null;
        };
    }
}
