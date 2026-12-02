package com.psthetech.swara.desktop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

record DesktopIdentity(SSLContext tls, X509Certificate certificate) {
    static DesktopIdentity create() throws IOException, GeneralSecurityException, InterruptedException {
        Path directory = Files.createTempDirectory("swara-tls-");
        Path store = directory.resolve("identity.p12");
        String password = UUID.randomUUID().toString();
        String executable = System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool";
        Path keytool = Path.of(System.getProperty("java.home"), "bin", executable);
        Process process = null;
        try {
            ProcessBuilder command = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "swara",
                    "-dname", "CN=Swara", "-keyalg", "RSA", "-keysize", "2048", "-validity", "365",
                    "-storetype", "PKCS12", "-keystore", store.toString(), "-storepass:env", "SWARA_STORE_PASSWORD");
            command.environment().put("SWARA_STORE_PASSWORD", password);
            process = command.redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(20, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IOException("Could not create a sharing identity with keytool.");
            }
            KeyStore keys = KeyStore.getInstance("PKCS12");
            try (var input = Files.newInputStream(store)) {
                keys.load(input, password.toCharArray());
            }
            KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            factory.init(keys, password.toCharArray());
            SSLContext tls = SSLContext.getInstance("TLS");
            tls.init(factory.getKeyManagers(), null, null);
            return new DesktopIdentity(tls, (X509Certificate) keys.getCertificate("swara"));
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(1, TimeUnit.SECONDS);
            }
            Files.deleteIfExists(store);
            Files.deleteIfExists(directory);
        }
    }
}
