package com.intellij.spellchecker.engine;

import com.intellij.openapi.util.text.StringUtil;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

public class Transformation {
    public String transform(String word) {
        if (word == null) return null;
        String trimmed = word.trim();
        return trimmed.length() < 3 ? null : StringUtil.toLowerCase(trimmed);
    }

    public Set<String> transform(Collection<String> words) {
        if (words == null || words.isEmpty()) return null;
        var result = new HashSet<String>();
        for (String word : words) {
            String normalized = transform(word);
            if (normalized != null) result.add(normalized);
        }
        return result;
    }
}
