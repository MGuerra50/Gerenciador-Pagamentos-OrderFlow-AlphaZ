package com.alphaz.orderflow.support;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.util.Base64;

import org.springframework.test.context.DynamicPropertyRegistry;

public final class JwtTestKeys {

    private static final Path DIRECTORY = createKeys();

    private JwtTestKeys() {
    }

    public static void configure(DynamicPropertyRegistry registry) {
        registry.add("orderflow.jwt.issuer", () -> "https://orderflow.test");
        registry.add("orderflow.jwt.audience", () -> "orderflow-api");
        registry.add("orderflow.jwt.access-token-ttl", () -> "PT15M");
        registry.add("orderflow.jwt.public-key", () -> DIRECTORY.resolve("public.pem").toUri().toString());
        registry.add("orderflow.jwt.private-key", () -> DIRECTORY.resolve("private.pem").toUri().toString());
    }

    private static Path createKeys() {
        try {
            Path directory = Files.createTempDirectory("orderflow-jwt-test-");
            directory.toFile().deleteOnExit();
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            var keyPair = generator.generateKeyPair();
            writePem(directory.resolve("public.pem"), "PUBLIC KEY", keyPair.getPublic().getEncoded());
            writePem(directory.resolve("private.pem"), "PRIVATE KEY", keyPair.getPrivate().getEncoded());
            return directory;
        } catch (IOException | GeneralSecurityException exception) {
            throw new IllegalStateException("Não foi possível preparar chaves efêmeras para testes.", exception);
        }
    }

    private static void writePem(Path path, String label, byte[] encoded) throws IOException {
        String body = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(encoded);
        Files.writeString(path, "-----BEGIN " + label + "-----\n" + body + "\n-----END " + label + "-----\n");
        path.toFile().deleteOnExit();
    }
}
