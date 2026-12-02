package com.psthetech.swara.ui.sharing;

import com.psthetech.swara.lan.LanLibrary;
import java.security.spec.ECGenParameterSpec;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.net.Socket;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.X509KeyManager;

final class AndroidSharingIdentity {
    private static final String KEY_ALIAS = "swara-lan-sharing-ec";

    private AndroidSharingIdentity() {}

    static LanLibrary.Server serve(String address, LanLibrary.Source source) throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        if (!keys.containsAlias(KEY_ALIAS)) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
            generator.initialize(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                    // Conscrypt hashes the TLS transcript before asking AndroidKeyStore to sign it.
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
                    .build());
            generator.generateKeyPair();
        }
        X509Certificate certificate = (X509Certificate) keys.getCertificate(KEY_ALIAS);
        PrivateKey privateKey = (PrivateKey) keys.getKey(KEY_ALIAS, null);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(new KeyManager[]{new X509KeyManager() {
            @Override public String[] getServerAliases(String type, Principal[] issuers) {
                return "EC".equals(type) ? new String[]{KEY_ALIAS} : null;
            }
            @Override public String chooseServerAlias(String type, Principal[] issuers, Socket socket) {
                return "EC".equals(type) ? KEY_ALIAS : null;
            }
            @Override public String[] getClientAliases(String type, Principal[] issuers) { return null; }
            @Override public String chooseClientAlias(String[] types, Principal[] issuers, Socket socket) { return null; }
            @Override public X509Certificate[] getCertificateChain(String alias) {
                return KEY_ALIAS.equals(alias) ? new X509Certificate[]{certificate} : null;
            }
            @Override public PrivateKey getPrivateKey(String alias) {
                return KEY_ALIAS.equals(alias) ? privateKey : null;
            }
        }}, null, null);
        return new LanLibrary.Server(tls, certificate, address, source);
    }
}
