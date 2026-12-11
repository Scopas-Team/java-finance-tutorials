package fr.scopas.tutorials.pqccert;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The certificates in src/test/resources/certs are fictional (*.exemple.test), self-signed and were made with the
 * JDK 25 keytool, ML-DSA-65 included. inventaire-exemple.pem holds all of them; the online tool offers it as a sample.
 */
class CertificateAuditTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    private static byte[] res(String name) throws IOException {
        try (InputStream in = CertificateAuditTest.class.getResourceAsStream("/certs/" + name)) {
            return in.readAllBytes();
        }
    }

    private static CertificateAudit.Cert one(String name) throws IOException {
        CertificateAudit.Report r = CertificateAudit.analyse(res(name), TODAY);
        assertThat(r.unreadable()).isEmpty();
        assertThat(r.certs()).hasSize(1);
        return r.certs().getFirst();
    }

    private static List<String> keys(CertificateAudit.Cert c) {
        return c.findings().stream().map(CertificateAudit.Finding::key).toList();
    }

    @Test
    void tlsServerCertificateWithRsa2048() throws IOException {
        CertificateAudit.Cert c = one("rsa2048.pem");
        assertThat(c.subject()).isEqualTo("CN=paiements.exemple.test, O=Banque Exemple SA, C=FR");
        assertThat(c.keyAlg()).isEqualTo("RSA-2048");
        assertThat(c.sigAlg()).isEqualTo("SHA-256 RSA");
        assertThat(c.serverAuth()).isTrue();
        assertThat(c.san()).containsExactly("paiements.exemple.test");
        assertThat(c.quantum()).isEqualTo(CertificateAudit.Quantum.VULNERABLE);
        // 200 days: within the CA/Browser Forum limit for certificates issued since 15 March 2026
        assertThat(keys(c)).containsExactly("WARNING|quantum", "INFO|cnsa-classic");
    }

    @Test
    void tlsCertificateLongerThanTheCaBrowserForumLimit() throws IOException {
        CertificateAudit.Cert c = one("ecp256.pem");
        assertThat(c.keyAlg()).isEqualTo("EC P-256");
        assertThat(keys(c)).containsExactly("WARNING|quantum", "INFO|cnsa-classic", "WARNING|tls-validity");
        assertThat(c.findings().get(2).args()).containsEntry("n", "397").containsEntry("max", "200");
    }

    @Test
    void longLivedKeysCrossTheDeadlines() throws IOException {
        assertThat(keys(one("interne2032.pem"))).containsExactly("WARNING|quantum", "WARNING|after-2030", "WARNING|rsa-112",
                "INFO|cnsa-classic");
        CertificateAudit.Cert root = one("ecp384ca.pem");
        assertThat(root.ca()).isTrue();
        assertThat(root.selfSigned()).isTrue();
        assertThat(keys(root)).containsExactly("WARNING|quantum", "WARNING|after-2035");
    }

    @Test
    void classicalWeaknesses() throws IOException {
        assertThat(keys(one("rsa1024.pem"))).containsExactly("ERROR|weak-rsa", "ERROR|weak-hash", "WARNING|quantum", "INFO|cnsa-classic");
        assertThat(keys(one("expired.pem"))).containsExactly("ERROR|expired", "WARNING|quantum");
        assertThat(keys(one("ed25519.pem"))).containsExactly("WARNING|quantum", "INFO|cnsa-classic");
    }

    @Test
    void postQuantumCertificate() throws IOException {
        CertificateAudit.Cert c = one("mldsa65.pem");
        assertThat(c.keyAlg()).isEqualTo("ML-DSA-65");
        assertThat(c.sigAlg()).isEqualTo("ML-DSA-65");
        assertThat(c.quantum()).isEqualTo(CertificateAudit.Quantum.PQC);
        // ML-DSA-65 is post-quantum, but the NSA (CNSA 2.0) requires ML-DSA-87 for national security systems
        assertThat(keys(c)).containsExactly("INFO|pqc", "INFO|cnsa-pqc");
    }

    @Test
    void readsABundleAndAgreesWithTheJdk() throws Exception {
        CertificateAudit.Report r = CertificateAudit.analyse(res("inventaire-exemple.pem"), TODAY);
        assertThat(r.certs()).hasSize(8);
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        List<X509Certificate> jdk = new ArrayList<>();
        cf.generateCertificates(new java.io.ByteArrayInputStream(res("inventaire-exemple.pem")))
                .forEach(c -> jdk.add((X509Certificate) c));
        for (int i = 0; i < jdk.size(); i++) {
            assertThat(r.certs().get(i).notAfter()).isEqualTo(jdk.get(i).getNotAfter().toInstant()
                    .atZone(java.time.ZoneOffset.UTC).toLocalDate());
            assertThat(r.certs().get(i).serial()).isEqualTo(jdk.get(i).getSerialNumber().toString(16).toUpperCase());
        }
    }

    @Test
    void unreadableBlocksAreReported() {
        String pem = "-----BEGIN CERTIFICATE-----\nMIIBAAAA\n-----END CERTIFICATE-----\n";
        CertificateAudit.Report r = CertificateAudit.analyse(pem.getBytes(StandardCharsets.US_ASCII), TODAY);
        assertThat(r.certs()).isEmpty();
        assertThat(r.unreadable()).containsExactly(1);
    }

    /** Writes each fixture with its findings to build/pqc-crosscheck for scopas-website/scripts/pqc-crosscheck.js. */
    @Test
    void exportForCrossCheck() throws IOException {
        Path out = Path.of("build", "pqc-crosscheck");
        Files.createDirectories(out);
        for (String f : List.of("rsa2048.pem", "rsa1024.pem", "ecp256.pem", "ecp384ca.pem", "ed25519.pem", "expired.pem",
                "mldsa65.pem", "interne2032.pem", "inventaire-exemple.pem")) {
            CertificateAudit.Report r = CertificateAudit.analyse(res(f), TODAY);
            List<String> lines = new ArrayList<>();
            for (CertificateAudit.Cert c : r.certs()) {
                lines.add(String.join(";", c.keyAlg(), c.sigAlg(), c.notBefore().toString(), c.notAfter().toString(),
                        c.quantum().name().toLowerCase(), String.valueOf(c.ca()), String.valueOf(c.serverAuth()),
                        String.valueOf(c.selfSigned()), c.subject(),
                        String.join(" ", keys(c))));
            }
            Files.write(out.resolve(f), res(f));
            Files.write(out.resolve(f + ".txt"), lines);
        }
    }
}
