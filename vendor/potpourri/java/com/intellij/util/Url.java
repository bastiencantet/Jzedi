package com.intellij.util;

import java.util.Map;

public interface Url {
    String getPath();
    boolean isInLocalFileSystem();
    String toDecodedForm();
    String toExternalForm();
    String getScheme();
    String getAuthority();
    String getParameters();
    boolean equalsIgnoreParameters(Url other);
    boolean equalsIgnoreCase(Url other);
    Url trimParameters();
    int hashCodeCaseInsensitive();
    Url resolve(String path);
    Url addParameters(Map<String,String> parameters);
    default Url removeParameter(String name) { return Urls.remove(this, name); }
}
