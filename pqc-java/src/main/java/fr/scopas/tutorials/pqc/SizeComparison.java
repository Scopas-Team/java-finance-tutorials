package fr.scopas.tutorials.pqc;

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.List;

/** Prints the public key and signature sizes, and the time to sign, of classical and post-quantum algorithms. */
public final class SizeComparison {

    /** Size of the X.509-encoded public key and of one signature, in bytes, and microseconds per signature. */
    public record Measure(String algorithm, int publicKeyBytes, int signatureBytes, long microsPerSign) {
    }

    private SizeComparison() {
    }

    public static Measure measure(String keyAlgorithm, String parameter, String signatureAlgorithm, int rounds)
            throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance(keyAlgorithm);
        if (keyAlgorithm.equals("RSA")) {
            generator.initialize(Integer.parseInt(parameter));
        } else if (keyAlgorithm.equals("EC")) {
            generator.initialize(new ECGenParameterSpec(parameter));
        }
        KeyPair keys = generator.generateKeyPair();
        Signature signature = Signature.getInstance(signatureAlgorithm);
        byte[] message = new byte[2_048];
        byte[] last = null;
        for (int i = 0; i < rounds; i++) {   // warm-up: let the JIT compile the code first
            signature.initSign(keys.getPrivate());
            signature.update(message);
            signature.sign();
        }
        long start = System.nanoTime();
        for (int i = 0; i < rounds; i++) {
            signature.initSign(keys.getPrivate());
            signature.update(message);
            last = signature.sign();
        }
        long micros = (System.nanoTime() - start) / 1_000 / rounds;
        String label = parameter == null ? keyAlgorithm : keyAlgorithm + " " + parameter;
        return new Measure(label, keys.getPublic().getEncoded().length, last.length, micros);
    }

    public static void main(String[] args) throws GeneralSecurityException {
        List<Measure> measures = List.of(
                measure("RSA", "2048", "SHA256withRSA", 200),
                measure("RSA", "3072", "SHA256withRSA", 100),
                measure("EC", "secp256r1", "SHA256withECDSA", 500),
                measure("ML-DSA-44", null, "ML-DSA", 500),
                measure("ML-DSA-65", null, "ML-DSA", 500),
                measure("ML-DSA-87", null, "ML-DSA", 500));
        System.out.printf("%-14s %12s %12s %12s%n", "Algorithm", "Public key", "Signature", "us/signature");
        for (Measure m : measures) {
            System.out.printf("%-14s %12d %12d %12d%n", m.algorithm(), m.publicKeyBytes(), m.signatureBytes(),
                    m.microsPerSign());
        }
    }
}
