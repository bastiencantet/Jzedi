package com.intellij.ide.passwordSafe;

import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import java.util.HashMap;
import java.util.Map;

/** Stores credentials in memory for the lifetime of the owning plugin window. */
public final class PasswordSafe implements Disposable {
    public static final Companion Companion = new Companion();
    private record Key(String service, String user, Class<?> requestor) {
        Key(CredentialAttributes attributes) {
            this(attributes.serviceName(), attributes.userName(), attributes.requestor());
        }
    }

    private final Map<Key, String> passwords = new HashMap<>();
    private boolean disposed;

    public static final class Companion {
        public PasswordSafe getInstance() {
            return ApplicationManager.getApplication().getService(PasswordSafe.class);
        }
    }

    public synchronized String getPassword(CredentialAttributes attributes) { return passwords.get(new Key(attributes)); }

    public synchronized void setPassword(CredentialAttributes attributes, String value) {
        if (disposed) throw new IllegalStateException("The plugin credential store was disposed");
        var key = new Key(attributes);
        if (value == null) passwords.remove(key);
        else passwords.put(key, value);
    }

    @Override public synchronized void dispose() {
        disposed = true;
        passwords.clear();
    }
}
