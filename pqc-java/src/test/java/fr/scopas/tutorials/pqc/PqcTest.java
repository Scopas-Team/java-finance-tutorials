package fr.scopas.tutorials.pqc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyStore;
import java.util.List;

import javax.crypto.AEADBadTagException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PqcTest {

    private static final byte[] PAIN_001 = """
            <Document xmlns="urn:iso:std:iso:20022:tech:xsd:pain.001.001.09">
              <CstmrCdtTrfInitn><GrpHdr><MsgId>PAY-2026-12-08-001</MsgId><NbOfTxs>1</NbOfTxs>
              <CtrlSum>1250.00</CtrlSum></GrpHdr></CstmrCdtTrfInitn>
            </Document>
            """.getBytes(StandardCharsets.UTF_8);

    @Test
    void mlDsaSignatureHasTheFips204SizeAndDetectsTampering() throws Exception {
        KeyPair keys = PqcSignatures.mlDsaKeyPair("ML-DSA-65");
        byte[] signature = PqcSignatures.sign(keys.getPrivate(), PAIN_001);

        assertThat(signature).hasSize(3_309);
        assertThat(PqcSignatures.verify(keys.getPublic(), PAIN_001, signature)).isTrue();

        byte[] tampered = new String(PAIN_001, StandardCharsets.UTF_8)
                .replace("1250.00", "9250.00").getBytes(StandardCharsets.UTF_8);
        assertThat(PqcSignatures.verify(keys.getPublic(), tampered, signature)).isFalse();
    }

    @Test
    void signatureSizesOfTheThreeParameterSets() throws Exception {
        assertThat(PqcSignatures.sign(PqcSignatures.mlDsaKeyPair("ML-DSA-44").getPrivate(), PAIN_001)).hasSize(2_420);
        assertThat(PqcSignatures.sign(PqcSignatures.mlDsaKeyPair("ML-DSA-87").getPrivate(), PAIN_001)).hasSize(4_627);
    }

    @Test
    void hybridSignatureNeedsBothParts() throws Exception {
        PqcSignatures.HybridKeys keys = PqcSignatures.HybridKeys.generate();
        PqcSignatures.HybridSignature hybrid = PqcSignatures.signHybrid(keys, PAIN_001);
        assertThat(PqcSignatures.verifyHybrid(keys, PAIN_001, hybrid)).isTrue();

        // A forged ML-DSA part (or ECDSA part) is enough to reject the message.
        byte[] forged = hybrid.mlDsa().clone();
        forged[100] ^= 1;
        assertThat(PqcSignatures.verifyHybrid(keys, PAIN_001,
                new PqcSignatures.HybridSignature(hybrid.ecdsa(), forged))).isFalse();
    }

    @Test
    void hybridEncryptionRoundTrip() throws Exception {
        HybridKeyExchange.RecipientKeys recipient = HybridKeyExchange.RecipientKeys.generate();
        HybridKeyExchange.Envelope envelope = HybridKeyExchange.encrypt(
                recipient.x25519().getPublic(), recipient.mlKem().getPublic(), PAIN_001);

        assertThat(envelope.mlKemEncapsulation()).hasSize(1_088);   // ML-KEM-768 ciphertext, FIPS 203
        assertThat(envelope.x25519Encapsulation()).hasSize(32);
        assertThat(HybridKeyExchange.decrypt(recipient.x25519().getPrivate(), recipient.mlKem().getPrivate(), envelope))
                .isEqualTo(PAIN_001);
    }

    @Test
    void alteredEncapsulationIsRejected() throws Exception {
        HybridKeyExchange.RecipientKeys recipient = HybridKeyExchange.RecipientKeys.generate();
        HybridKeyExchange.Envelope envelope = HybridKeyExchange.encrypt(
                recipient.x25519().getPublic(), recipient.mlKem().getPublic(), PAIN_001);
        byte[] altered = envelope.mlKemEncapsulation().clone();
        altered[0] ^= 1;
        HybridKeyExchange.Envelope bad = new HybridKeyExchange.Envelope(
                envelope.x25519Encapsulation(), altered, envelope.iv(), envelope.ciphertext());

        assertThatThrownBy(() -> HybridKeyExchange.decrypt(
                recipient.x25519().getPrivate(), recipient.mlKem().getPrivate(), bad))
                .isInstanceOf(AEADBadTagException.class);
    }

    @Test
    void inventoryFindsVulnerableAlgorithmsInCode(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("Signer.java"), """
                class Signer {
                    KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
                    Signature s = Signature.getInstance("SHA256withECDSA");
                    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                    Signature pq = Signature.getInstance("ML-DSA");
                }
                """);

        List<CryptoInventory.CodeFinding> findings = CryptoInventory.scanSources(dir);

        assertThat(findings).extracting(CryptoInventory.CodeFinding::line, CryptoInventory.CodeFinding::algorithm)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(2, "RSA"),
                        org.assertj.core.groups.Tuple.tuple(3, "ECDSA"));
    }

    @Test
    void inventoryFlagsCertificatesInAKeyStore(@TempDir Path dir) throws Exception {
        Path store = dir.resolve("test.p12");
        keytool(store, "legacy", "RSA");
        keytool(store, "migrated", "ML-DSA-65");

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(store)) {
            keyStore.load(in, "changeit".toCharArray());
        }

        assertThat(CryptoInventory.scanKeyStore(keyStore))
                .extracting(CryptoInventory.KeyFinding::alias, CryptoInventory.KeyFinding::quantumVulnerable)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("legacy", true),
                        org.assertj.core.groups.Tuple.tuple("migrated", false));
    }

    private static void keytool(Path store, String alias, String algorithm) throws Exception {
        Path keytool = Path.of(System.getProperty("java.home"), "bin", "keytool");
        Process process = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", alias,
                "-keyalg", algorithm, "-dname", "CN=" + alias, "-validity", "1",
                "-keystore", store.toString(), "-storetype", "PKCS12", "-storepass", "changeit")
                .redirectErrorStream(true).start();
        process.getInputStream().transferTo(OutputStreamSink.INSTANCE);
        assertThat(process.waitFor()).isZero();
    }

    /** Discards keytool's output. */
    private static final class OutputStreamSink extends java.io.OutputStream {
        static final OutputStreamSink INSTANCE = new OutputStreamSink();

        @Override
        public void write(int b) {
        }
    }
}
