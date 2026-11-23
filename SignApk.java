import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

class SignApk {
    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            throw new IllegalArgumentException("Expected: PKCS12 alias input.apk output.apk");
        }
        String password = System.getenv("FKG_SIGNING_PASSWORD");
        if (password == null) throw new IllegalArgumentException("FKG_SIGNING_PASSWORD is missing");
        char[] secret = password.toCharArray();
        KeyStore store = KeyStore.getInstance("PKCS12");
        PrivateKey privateKey;
        List<X509Certificate> chain;
        try (InputStream stream = Files.newInputStream(Path.of(args[0]))) {
            store.load(stream, secret);
            privateKey = (PrivateKey) store.getKey(args[1], secret);
            chain = Arrays.stream(store.getCertificateChain(args[1]))
                    .map(X509Certificate.class::cast).toList();
        } finally {
            Arrays.fill(secret, '\0');
        }
        File output = new File(args[3]);
        ApkSigner.SignerConfig signer = new ApkSigner.SignerConfig.Builder("FKGTEST", privateKey, chain).build();
        new ApkSigner.Builder(List.of(signer))
                .setInputApk(new File(args[2]))
                .setOutputApk(output)
                .setMinSdkVersion(24)
                .setAlignmentPreserved(true)
                .setLibraryPageAlignmentBytes(16384)
                .setV1SigningEnabled(false)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .setV4SigningEnabled(false)
                .build().sign();
        ApkVerifier.Result result = new ApkVerifier.Builder(output).build().verify();
        if (!result.isVerified() || !result.isVerifiedUsingV2Scheme() || !result.isVerifiedUsingV3Scheme()
                || !result.getSignerCertificates().equals(List.of(chain.getFirst()))) {
            throw new IllegalStateException("APK signature verification failed: " + result.getAllErrors());
        }
        byte[] fingerprint = MessageDigest.getInstance("SHA-256").digest(chain.getFirst().getEncoded());
        System.out.println("APK Signature Scheme v2 and v3 verified");
        System.out.println("Signer SHA-256 " + HexFormat.of().withUpperCase().formatHex(fingerprint));
    }
}
