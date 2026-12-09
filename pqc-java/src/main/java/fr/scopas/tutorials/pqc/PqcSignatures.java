package fr.scopas.tutorials.pqc;

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;

/**
 * Post-quantum signatures with ML-DSA (FIPS 204), built into the JDK since Java 24 (JEP 497),
 * and a hybrid signature: ECDSA P-256 and ML-DSA-65 side by side, both must verify.
 */
public final class PqcSignatures {

    private PqcSignatures() {
    }

    /** Generates an ML-DSA key pair: ML-DSA-44, ML-DSA-65 or ML-DSA-87. */
    public static KeyPair mlDsaKeyPair(String parameterSet) throws GeneralSecurityException {
        return KeyPairGenerator.getInstance(parameterSet).generateKeyPair();
    }

    /** Signs a message (for example the bytes of a pain.001 file) with ML-DSA. */
    public static byte[] sign(PrivateKey key, byte[] message) throws GeneralSecurityException {
        Signature signature = Signature.getInstance("ML-DSA");
        signature.initSign(key);
        signature.update(message);
        return signature.sign();
    }

    /** Verifies an ML-DSA signature. */
    public static boolean verify(PublicKey key, byte[] message, byte[] signatureBytes)
            throws GeneralSecurityException {
        Signature signature = Signature.getInstance("ML-DSA");
        signature.initVerify(key);
        signature.update(message);
        return signature.verify(signatureBytes);
    }

    /** The two key pairs of a hybrid signer: one classical, one post-quantum. */
    public record HybridKeys(KeyPair ecdsa, KeyPair mlDsa) {

        public static HybridKeys generate() throws GeneralSecurityException {
            KeyPairGenerator ec = KeyPairGenerator.getInstance("EC");
            ec.initialize(new ECGenParameterSpec("secp256r1"));
            return new HybridKeys(ec.generateKeyPair(), mlDsaKeyPair("ML-DSA-65"));
        }
    }

    /** A hybrid signature: both parts travel together. */
    public record HybridSignature(byte[] ecdsa, byte[] mlDsa) {
    }

    /** Signs the same message with ECDSA and with ML-DSA. */
    public static HybridSignature signHybrid(HybridKeys keys, byte[] message) throws GeneralSecurityException {
        Signature ecdsa = Signature.getInstance("SHA256withECDSA");
        ecdsa.initSign(keys.ecdsa().getPrivate());
        ecdsa.update(message);
        return new HybridSignature(ecdsa.sign(), sign(keys.mlDsa().getPrivate(), message));
    }

    /**
     * Accepts the message only if both signatures are valid: the hybrid stays secure as long as
     * one of the two algorithms is unbroken.
     */
    public static boolean verifyHybrid(HybridKeys keys, byte[] message, HybridSignature hybrid)
            throws GeneralSecurityException {
        Signature ecdsa = Signature.getInstance("SHA256withECDSA");
        ecdsa.initVerify(keys.ecdsa().getPublic());
        ecdsa.update(message);
        boolean classicalOk = ecdsa.verify(hybrid.ecdsa());
        boolean postQuantumOk = verify(keys.mlDsa().getPublic(), message, hybrid.mlDsa());
        return classicalOk && postQuantumOk;
    }
}
