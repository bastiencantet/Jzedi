package org.jetbrains.yaml;

public interface YAMLTokenTypes {
    YAMLElementType COMMENT = new YAMLElementType("comment");
    YAMLElementType WHITESPACE = new YAMLElementType("whitespace");
    YAMLElementType INDENT = new YAMLElementType("indent");
    YAMLElementType EOL = new YAMLElementType("eol");
}
