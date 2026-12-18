package com.intellij.util;

import com.intellij.openapi.vfs.VirtualFile;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class Urls {
    public static final Urls INSTANCE = new Urls();
    private Urls() {}

    private record Parsed(URI uri) implements Url {
        @Override public String getScheme() { return uri.getScheme(); }
        @Override public String getAuthority() { return uri.getAuthority(); }
        @Override public String getPath() { return uri.isOpaque() ? uri.getSchemeSpecificPart() : uri.getPath(); }
        @Override public boolean isInLocalFileSystem() { return "file".equalsIgnoreCase(getScheme()); }
        @Override public String toExternalForm() { return uri.toASCIIString(); }
        @Override public String toString() { return toExternalForm(); }
        @Override public String toDecodedForm() { return decode(toExternalForm()); }
        @Override public String getParameters() {
            String suffix = toExternalForm().substring(base().length());
            return suffix.isEmpty() ? null : suffix;
        }
        private String base() {
            String text = toExternalForm();
            int fragment = text.indexOf('#'), query = text.indexOf('?');
            return text.substring(0, Math.min(query < 0 ? text.length() : query, fragment < 0 ? text.length() : fragment));
        }
        @Override public boolean equalsIgnoreParameters(Url other) { return other != null && trimParameters().equals(other.trimParameters()); }
        @Override public boolean equalsIgnoreCase(Url other) { return other != null && toExternalForm().equalsIgnoreCase(other.toExternalForm()); }
        @Override public int hashCodeCaseInsensitive() { return toExternalForm().toLowerCase(Locale.ROOT).hashCode(); }
        @Override public Url trimParameters() { return newFromEncoded(base()); }
        @Override public Url resolve(String path) { return new Parsed(uri.resolve(path.replace(" ", "%20")).normalize()); }
        @Override public Url addParameters(Map<String,String> values) {
            if (values.isEmpty()) return this;
            var query = new StringBuilder(Objects.toString(uri.getRawQuery(), ""));
            if (!query.isEmpty()) query.append('&');
            encodeParameters(values, query);
            return withQuery(query.toString());
        }
        Url withQuery(String query) {
            String fragment = uri.getRawFragment();
            return newFromEncoded(base() + (query.isEmpty() ? "" : "?" + query) + (fragment == null ? "" : "#" + fragment));
        }
    }

    private static String decode(String value) { return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8); }
    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"); }
    static Url remove(Url url, String key) {
        Parsed parsed = new Parsed(URI.create(url.toExternalForm()));
        String query = parsed.uri.getRawQuery();
        if (query == null) return url;
        var remaining = new StringJoiner("&");
        for (String item : query.split("&")) if (!decode(item.split("=", 2)[0]).equals(key)) remaining.add(item);
        return parsed.withQuery(remaining.toString());
    }
    public static void encodeParameters(Map<String,String> parameters, StringBuilder output) {
        var items = new StringJoiner("&");
        parameters.forEach((k,v) -> items.add(encode(k) + (v == null ? "" : "=" + encode(v))));
        output.append(items);
    }
    public static Url newUrl(String scheme, String authority, String path) {
        try {
            if (authority != null && !path.isEmpty() && !path.startsWith("/")) path = "/" + path;
            return new Parsed(new URI(scheme, authority, path, null, null));
        } catch (URISyntaxException invalid) { throw new IllegalArgumentException(invalid); }
    }
    public static Url newUrl(String scheme, String authority, String path, String parameters) {
        return newFromEncoded(newUrl(scheme, authority, path).toExternalForm() + Objects.toString(parameters, ""));
    }
    public static Url newUrl(String scheme, String authority, String path, Map<String,String> parameters) {
        return newUrl(scheme, authority, path).addParameters(parameters);
    }
    public static Url newUri(String scheme, String part) {
        try { return new Parsed(new URI(scheme, part, null)); }
        catch (URISyntaxException error) { throw new IllegalArgumentException(error); }
    }
    public static Url newLocalFileUrl(String path) { return newUrl("file", "", path); }
    public static Url newLocalFileUrl(VirtualFile file) { return newLocalFileUrl(file.getPath()); }
    public static Url newFromVirtualFile(VirtualFile file) { return newFromIdea(file.getUrl()); }
    public static Url newUnparsable(String text) {
        try {
            String literal = new URI(null, null, text, null).toASCIIString().replace(":", "%3A");
            return newFromEncoded(literal);
        } catch (URISyntaxException invalid) { throw new IllegalArgumentException(invalid); }
    }
    public static Url newFromEncoded(String text) { return new Parsed(URI.create(text)); }
    public static Url parseEncoded(String text) {
        try { return text == null || text.isBlank() ? null : newFromEncoded(text); }
        catch (IllegalArgumentException invalid) { return null; }
    }
    public static Url newHttpUrl(String authority, String path) { return newUrl("http", authority, path); }
    public static Url newHttpUrl(String authority, String path, String parameters) { return newUrl("http", authority, path, parameters); }
    public static Url newFromIdea(CharSequence value) { return newFromEncoded(value.toString().replace(" ", "%20")); }
    public static Url parseFromIdea(CharSequence value) { return value == null ? null : parseEncoded(value.toString().replace(" ", "%20")); }
    public static Url parse(String value, boolean local) {
        var url = parseFromIdea(value);
        return url != null && local && url.getScheme() == null ? newLocalFileUrl(value) : url;
    }
    public static URI toUriWithoutParameters(Url value) { return URI.create(value.trimParameters().toExternalForm()); }
    public static URI parseAsJavaUriWithoutParameters(String value) {
        Url parsed = parseFromIdea(value);
        return parsed == null ? null : toUriWithoutParameters(parsed);
    }
    public static boolean equalsIgnoreParameters(Url url, Collection<? extends Url> candidates) {
        return equalsIgnoreParameters(url, candidates, true);
    }
    public static boolean equalsIgnoreParameters(Url url, Collection<? extends Url> candidates, boolean caseSensitive) {
        return candidates.stream().anyMatch(other -> INSTANCE.equals(url, other, caseSensitive, true));
    }
    public static boolean equalsIgnoreParameters$default(Url url, Collection<? extends Url> candidates, boolean caseSensitive, int mask, Object unused) {
        return equalsIgnoreParameters(url, candidates, (mask & 4) != 0 || caseSensitive);
    }
    public boolean equalsIgnoreParameters(Url url, VirtualFile file) { return url.equalsIgnoreParameters(newFromVirtualFile(file)); }
    public boolean equals(Url left, Url right, boolean caseSensitive, boolean ignoreParameters) {
        if (left == null || right == null) return left == right;
        if (ignoreParameters) { left = left.trimParameters(); right = right.trimParameters(); }
        return caseSensitive ? left.equals(right) : left.equalsIgnoreCase(right);
    }
}
