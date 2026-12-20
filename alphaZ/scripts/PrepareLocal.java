import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

class PrepareLocal {

    public static void main(String[] args) throws Exception {
        Path destination = args.length == 0 ? Path.of(".") : Path.of(args[0]);
        Files.createDirectories(destination);
        Path environment = destination.resolve(".env");
        if (!Files.exists(environment)) {
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            String template = Files.readString(Path.of(".env.example"), StandardCharsets.UTF_8);
            Files.writeString(environment, template.replace("substitua_por_uma_senha_local", HexFormat.of().formatHex(random)),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
            permissions(environment, "rw-------");
        }
        Path directory = destination.resolve(".secrets");
        Files.createDirectories(directory);
        permissions(directory, "rwx------");
        Path privateKey = directory.resolve("jwt-private.pem");
        Path publicKey = directory.resolve("jwt-public.pem");
        if (Files.exists(privateKey) != Files.exists(publicKey)) {
            throw new IllegalStateException("Par JWT incompleto. Confira os arquivos existentes antes de gerar novas chaves.");
        }
        if (!Files.exists(privateKey)) {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(3072);
            var pair = generator.generateKeyPair();
            writePem(privateKey, "PRIVATE KEY", pair.getPrivate().getEncoded());
            writePem(publicKey, "PUBLIC KEY", pair.getPublic().getEncoded());
        }
        permissions(privateKey, "rw-r--r--");
        permissions(publicKey, "rw-r--r--");
        System.out.println("Ambiente local preparado. Arquivos existentes foram preservados; nenhum segredo foi exibido.");
    }

    private static void writePem(Path file, String label, byte[] encoded) throws Exception {
        String body = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(encoded);
        Files.writeString(file, "-----BEGIN " + label + "-----\n" + body + "\n-----END " + label + "-----\n",
                StandardCharsets.US_ASCII, StandardOpenOption.CREATE_NEW);
    }

    private static void permissions(Path path, String permissions) throws Exception {
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions));
        }
    }
}
