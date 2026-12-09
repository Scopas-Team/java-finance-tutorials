package fr.scopas.tutorials.pqc;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The first step of a post-quantum migration: finding where quantum-vulnerable public-key
 * cryptography (RSA, DSA, Diffie-Hellman, elliptic curves) is used, in Java sources and in key stores.
 *
 * <p>Symmetric algorithms (AES-256) and hashes (SHA-256 and above) are not affected in the same
 * way and are not reported.
 */
public final class CryptoInventory {

    /** Public-key algorithms that a large quantum computer would break (Shor's algorithm). */
    public static final Set<String> QUANTUM_VULNERABLE =
            Set.of("RSA", "DSA", "DH", "DiffieHellman", "EC", "ECDSA", "ECDH", "EdDSA", "Ed25519", "Ed448",
                    "XDH", "X25519", "X448", "RSASSA-PSS");

    /** Algorithm names passed to getInstance(...) or used in a "withRSA"-style signature name. */
    private static final Pattern GET_INSTANCE =
            Pattern.compile("getInstance\\(\\s*\"([A-Za-z0-9-]+)\"");
    private static final Pattern SIGNATURE_NAME =
            Pattern.compile("\"[A-Za-z0-9-]+with(RSA|ECDSA|DSA|RSA/PSS)\"");

    private CryptoInventory() {
    }

    /** A place in the code that uses a quantum-vulnerable algorithm. */
    public record CodeFinding(Path file, int line, String algorithm) {
    }

    /** A key or certificate in a key store, with its public-key algorithm. */
    public record KeyFinding(String alias, String algorithm, String subject, boolean quantumVulnerable) {
    }

    /** Scans every .java file under a folder. */
    public static List<CodeFinding> scanSources(Path root) throws IOException {
        List<CodeFinding> findings = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(f -> f.toString().endsWith(".java")).sorted().forEach(file -> {
                try {
                    List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                    for (int i = 0; i < lines.size(); i++) {
                        for (String algorithm : vulnerableAlgorithms(lines.get(i))) {
                            findings.add(new CodeFinding(file, i + 1, algorithm));
                        }
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        }
        return findings;
    }

    /** The quantum-vulnerable algorithms named on one line of code. */
    static List<String> vulnerableAlgorithms(String line) {
        List<String> found = new ArrayList<>();
        Matcher m = GET_INSTANCE.matcher(line);
        while (m.find()) {
            String name = m.group(1);
            if (QUANTUM_VULNERABLE.contains(name)) {
                found.add(name);
            }
        }
        Matcher s = SIGNATURE_NAME.matcher(line);
        while (s.find()) {
            found.add(s.group(1));
        }
        return found;
    }

    /** Lists the certificates of a key store (JKS, PKCS12) and flags the quantum-vulnerable ones. */
    public static List<KeyFinding> scanKeyStore(KeyStore store) throws KeyStoreException {
        List<KeyFinding> findings = new ArrayList<>();
        for (String alias : Collections.list(store.aliases())) {
            Certificate certificate = store.getCertificate(alias);
            if (certificate == null) {
                continue;
            }
            String algorithm = certificate.getPublicKey().getAlgorithm();
            String subject = certificate instanceof X509Certificate x509
                    ? x509.getSubjectX500Principal().getName() : "";
            findings.add(new KeyFinding(alias, algorithm, subject, QUANTUM_VULNERABLE.contains(algorithm)));
        }
        findings.sort((a, b) -> a.alias().compareTo(b.alias()));
        return findings;
    }
}
