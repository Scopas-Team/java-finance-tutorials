package fr.scopas.tutorials.pqc;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KDF;
import javax.crypto.KEM;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.HKDFParameterSpec;

/**
 * Encrypting a file for a recipient so that data harvested today cannot be decrypted by a future
 * quantum computer ("harvest now, decrypt later").
 *
 * <p>Hybrid key establishment: X25519 (DHKEM, classical) and ML-KEM-768 (FIPS 203, post-quantum,
 * JEP 496). The two shared secrets are combined with HKDF-SHA256 (JEP 510) into one AES-256 key,
 * which encrypts the data with AES-GCM. An attacker has to break both X25519 and ML-KEM.
 *
 * <p>A teaching example: in production, prefer a standard format (TLS 1.3 hybrid groups, HPKE,
 * CMS) once your libraries support it, rather than your own envelope.
 */
public final class HybridKeyExchange {

    private static final byte[] INFO = "scopas-tutorial hybrid X25519+ML-KEM-768 v1".getBytes(StandardCharsets.UTF_8);
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private HybridKeyExchange() {
    }

    /** The recipient's long-term key pairs. Only the public keys are shared. */
    public record RecipientKeys(KeyPair x25519, KeyPair mlKem) {

        public static RecipientKeys generate() throws GeneralSecurityException {
            return new RecipientKeys(
                    KeyPairGenerator.getInstance("X25519").generateKeyPair(),
                    KeyPairGenerator.getInstance("ML-KEM-768").generateKeyPair());
        }
    }

    /** What the sender stores or transmits: the two encapsulations, the IV and the ciphertext. */
    public record Envelope(byte[] x25519Encapsulation, byte[] mlKemEncapsulation, byte[] iv, byte[] ciphertext) {
    }

    /** Encrypts data with only the recipient's public keys. */
    public static Envelope encrypt(PublicKey x25519, PublicKey mlKem, byte[] plaintext) throws GeneralSecurityException {
        KEM.Encapsulated classical = KEM.getInstance("DHKEM").newEncapsulator(x25519).encapsulate();
        KEM.Encapsulated postQuantum = KEM.getInstance("ML-KEM").newEncapsulator(mlKem).encapsulate();
        SecretKey aesKey = combine(classical.key(), postQuantum.key(),
                classical.encapsulation(), postQuantum.encapsulation());

        byte[] iv = new byte[IV_LENGTH];
        new SecureRandom().nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, aesKey, new GCMParameterSpec(TAG_BITS, iv));
        return new Envelope(classical.encapsulation(), postQuantum.encapsulation(), iv, cipher.doFinal(plaintext));
    }

    /** Decrypts with the recipient's private keys; fails if anything was altered. */
    public static byte[] decrypt(PrivateKey x25519, PrivateKey mlKem, Envelope envelope) throws GeneralSecurityException {
        SecretKey classical = KEM.getInstance("DHKEM").newDecapsulator(x25519)
                .decapsulate(envelope.x25519Encapsulation());
        SecretKey postQuantum = KEM.getInstance("ML-KEM").newDecapsulator(mlKem)
                .decapsulate(envelope.mlKemEncapsulation());
        SecretKey aesKey = combine(classical, postQuantum,
                envelope.x25519Encapsulation(), envelope.mlKemEncapsulation());

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, aesKey, new GCMParameterSpec(TAG_BITS, envelope.iv()));
        return cipher.doFinal(envelope.ciphertext());
    }

    /** HKDF over both shared secrets, bound to both encapsulations. */
    static SecretKey combine(SecretKey classical, SecretKey postQuantum, byte[] classicalCt, byte[] postQuantumCt)
            throws GeneralSecurityException {
        byte[] ikm = concat(classical.getEncoded(), postQuantum.getEncoded());
        byte[] salt = concat(classicalCt, postQuantumCt);
        try {
            return KDF.getInstance("HKDF-SHA256").deriveKey("AES",
                    HKDFParameterSpec.ofExtract().addIKM(ikm).addSalt(salt).thenExpand(INFO, 32));
        } finally {
            Arrays.fill(ikm, (byte) 0);
        }
    }

    private static byte[] concat(byte[] a, byte[] b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(a.length + b.length);
        out.writeBytes(a);
        out.writeBytes(b);
        return out.toByteArray();
    }
}
