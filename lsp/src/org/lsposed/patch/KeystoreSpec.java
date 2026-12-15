/*
 * Derived from JingMatrix/LSPatch v1.2, GPL-3.0.
 * Android adaptation: explicitly open the converted upstream key as PKCS12.
 */
package org.lsposed.patch;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;

public final class KeystoreSpec {
    private final File file;
    private final String password;
    private final String alias;
    private final String aliasPassword;

    private KeystoreSpec(File file, String password, String alias, String aliasPassword) {
        this.file = file;
        this.password = password;
        this.alias = alias;
        this.aliasPassword = aliasPassword;
    }

    public static KeystoreSpec builtIn() {
        return new KeystoreSpec(null, "123456", "key0", "123456");
    }

    public static KeystoreSpec of(File file, String password, String alias, String aliasPassword) {
        return file == null ? builtIn() : new KeystoreSpec(file, password, alias, aliasPassword);
    }

    public boolean isBuiltIn() { return file == null; }
    public String alias() { return alias; }
    public String aliasPassword() { return aliasPassword; }

    InputStream open(ClassLoader loader) throws IOException {
        if (file != null) return new FileInputStream(file);
        InputStream stream = loader.getResourceAsStream("assets/lspatch-signing.p12");
        if (stream == null) throw new PatchException("The LSPatch signing key is missing");
        return stream;
    }

    KeyStore load(ClassLoader loader) throws IOException {
        try {
            KeyStore store = KeyStore.getInstance("PKCS12");
            try (InputStream stream = open(loader)) {
                store.load(stream, password.toCharArray());
            }
            return store;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new PatchException("Failed to load the signing keystore", e);
        }
    }

    @Override public String toString() { return isBuiltIn() ? "built-in keystore" : file.getPath(); }
}
