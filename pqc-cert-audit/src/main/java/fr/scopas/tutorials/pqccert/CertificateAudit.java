package fr.scopas.tutorials.pqccert;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Post-quantum audit of X.509 certificates: for each certificate, whether its key would be broken by a quantum
 * computer (RSA, elliptic curves, EdDSA, DSA) or is post-quantum (ML-DSA, SLH-DSA, ML-KEM, LMS, XMSS), plus the
 * classical weaknesses (short RSA keys, SHA-1 or MD5 signatures, expiry) and the deadlines that apply: the
 * European roadmap (critical systems by end 2030, as much as possible by 2035), the ANSSI key sizes (RSA 3072 bits
 * beyond 2030), the NSA profiles (CNSA 1.0 sizes meanwhile, CNSA 2.0 algorithms) and the CA/Browser Forum limits on the validity of public TLS certificates (ballot SC-081).
 *
 * <p>It reads the DER itself rather than through {@code CertificateFactory}, so it also reports algorithms the
 * running JDK does not know (SLH-DSA, LMS, composite keys...). The online checker on scopas.fr applies the
 * same rules.
 */
public final class CertificateAudit {

    public enum Severity { ERROR, WARNING, INFO }

    public enum Quantum { VULNERABLE, PQC, UNKNOWN }

    public record Finding(Severity severity, String code, Map<String, String> args) {
        public String key() {
            return severity + "|" + code;
        }
    }

    public record Cert(String subject, String issuer, String serial, LocalDate notBefore, LocalDate notAfter,
                       boolean selfSigned, boolean ca, boolean serverAuth, List<String> san, String keyOid,
                       String keyAlg, int keyBits, Quantum quantum, String sigAlg, String sigHash,
                       List<Finding> findings) {
    }

    /** The certificates read, and the 1-based positions of blocks that could not be read. */
    public record Report(List<Cert> certs, List<Integer> unreadable) {
    }

    private static final Map<String, String[]> KEY_ALGS = new HashMap<>();
    private static final Map<String, Object[]> CURVES = new HashMap<>();
    private static final Map<String, String[]> SIG_ALGS = new HashMap<>();
    private static final Map<String, String> ATTRS = Map.of("2.5.4.3", "CN", "2.5.4.10", "O", "2.5.4.11", "OU",
            "2.5.4.6", "C", "2.5.4.7", "L", "2.5.4.8", "ST");
    private static final String SERVER_AUTH = "1.3.6.1.5.5.7.3.1";
    /** NSA CNSA 2.0 public-key algorithms (CNSS Policy 15); meanwhile CNSA 1.0 accepts RSA 3072+ and P-384/P-521. */
    private static final List<String> CNSA2 = List.of("ML-DSA-87", "ML-KEM-1024", "HSS/LMS", "XMSS", "XMSS^MT");
    /** CA/Browser Forum ballot SC-081: maximum validity of publicly trusted TLS certificates, by issue date. */
    private static final Object[][] TLS_LIMITS = {
            {LocalDate.of(2029, 3, 15), 47}, {LocalDate.of(2027, 3, 15), 100}, {LocalDate.of(2026, 3, 15), 200}};
    private static final LocalDate END_2030 = LocalDate.of(2030, 12, 31);
    private static final LocalDate END_2035 = LocalDate.of(2035, 12, 31);

    static {
        String v = "vulnerable", p = "pqc";
        String[][] keys = {
                {"1.2.840.113549.1.1.1", "RSA", v}, {"1.2.840.113549.1.1.10", "RSA-PSS", v},
                {"1.2.840.10045.2.1", "EC", v}, {"1.3.101.112", "Ed25519", v}, {"1.3.101.113", "Ed448", v},
                {"1.3.101.110", "X25519", v}, {"1.3.101.111", "X448", v}, {"1.2.840.10040.4.1", "DSA", v},
                {"1.2.840.10046.2.1", "DH", v},
                {"2.16.840.1.101.3.4.3.17", "ML-DSA-44", p}, {"2.16.840.1.101.3.4.3.18", "ML-DSA-65", p},
                {"2.16.840.1.101.3.4.3.19", "ML-DSA-87", p}, {"2.16.840.1.101.3.4.4.1", "ML-KEM-512", p},
                {"2.16.840.1.101.3.4.4.2", "ML-KEM-768", p}, {"2.16.840.1.101.3.4.4.3", "ML-KEM-1024", p},
                {"1.2.840.113549.1.9.16.3.17", "HSS/LMS", p}, {"1.3.6.1.5.5.7.6.34", "XMSS", p},
                {"1.3.6.1.5.5.7.6.35", "XMSS^MT", p}};
        for (String[] k : keys) {
            KEY_ALGS.put(k[0], new String[] {k[1], k[2]});
        }
        String[] slh = {"SHA2-128s", "SHA2-128f", "SHA2-192s", "SHA2-192f", "SHA2-256s", "SHA2-256f",
                "SHAKE-128s", "SHAKE-128f", "SHAKE-192s", "SHAKE-192f", "SHAKE-256s", "SHAKE-256f"};
        for (int i = 0; i < slh.length; i++) {
            KEY_ALGS.put("2.16.840.1.101.3.4.3." + (20 + i), new String[] {"SLH-DSA-" + slh[i], p});
        }
        Object[][] curves = {{"1.2.840.10045.3.1.7", "P-256", 256}, {"1.3.132.0.34", "P-384", 384},
                {"1.3.132.0.35", "P-521", 521}, {"1.3.132.0.10", "secp256k1", 256},
                {"1.3.36.3.3.2.8.1.1.7", "brainpoolP256r1", 256}, {"1.3.36.3.3.2.8.1.1.11", "brainpoolP384r1", 384},
                {"1.3.36.3.3.2.8.1.1.13", "brainpoolP512r1", 512}};
        for (Object[] c : curves) {
            CURVES.put((String) c[0], new Object[] {c[1], c[2]});
        }
        String[][] sigs = {{"1.2.840.113549.1.1.4", "MD5 RSA", "md5"}, {"1.2.840.113549.1.1.5", "SHA-1 RSA", "sha1"},
                {"1.2.840.113549.1.1.11", "SHA-256 RSA", ""}, {"1.2.840.113549.1.1.12", "SHA-384 RSA", ""},
                {"1.2.840.113549.1.1.13", "SHA-512 RSA", ""}, {"1.2.840.113549.1.1.10", "RSA-PSS", ""},
                {"1.2.840.10045.4.1", "SHA-1 ECDSA", "sha1"}, {"1.2.840.10045.4.3.2", "SHA-256 ECDSA", ""},
                {"1.2.840.10045.4.3.3", "SHA-384 ECDSA", ""}, {"1.2.840.10045.4.3.4", "SHA-512 ECDSA", ""},
                {"1.3.101.112", "Ed25519", ""}, {"1.3.101.113", "Ed448", ""}, {"1.2.840.10040.4.3", "SHA-1 DSA", "sha1"},
                {"2.16.840.1.101.3.4.3.2", "SHA-256 DSA", ""}};
        for (String[] s : sigs) {
            SIG_ALGS.put(s[0], new String[] {s[1], s[2]});
        }
        KEY_ALGS.forEach((oid, k) -> {
            if (k[1].equals(p)) {
                SIG_ALGS.putIfAbsent(oid, new String[] {k[0], ""});
            }
        });
    }

    private CertificateAudit() {
    }

    // ------------------------------------------------------------------------------------------- DER

    private record Tlv(int tag, int start, int end) {
    }

    private static Tlv tlv(byte[] b, int p) {
        if (p + 2 > b.length) {
            throw new IllegalArgumentException("der");
        }
        int tag = b[p] & 255, len = b[p + 1] & 255, h = 2;
        if ((len & 0x80) != 0) {
            int n = len & 0x7f;
            if (n < 1 || n > 4 || p + 2 + n > b.length) {
                throw new IllegalArgumentException("der");
            }
            long l = 0;
            for (int i = 0; i < n; i++) {
                l = l * 256 + (b[p + 2 + i] & 255);
            }
            if (l > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("der");
            }
            len = (int) l;
            h += n;
        }
        if ((long) p + h + len > b.length) {
            throw new IllegalArgumentException("der");
        }
        return new Tlv(tag, p + h, p + h + len);
    }

    private static List<Tlv> children(byte[] b, Tlv t) {
        List<Tlv> out = new ArrayList<>();
        int p = t.start();
        while (p < t.end()) {
            Tlv c = tlv(b, p);
            out.add(c);
            p = c.end();
        }
        return out;
    }

    private static String oid(byte[] b, Tlv t) {
        StringBuilder s = new StringBuilder();
        long v = 0;
        boolean first = true;
        for (int i = t.start(); i < t.end(); i++) {
            v = v * 128 + (b[i] & 0x7f);
            if ((b[i] & 0x80) == 0) {
                if (first) {
                    long f = v < 40 ? 0 : v < 80 ? 1 : 2;
                    s.append(f).append('.').append(v - 40 * f);
                    first = false;
                } else {
                    s.append('.').append(v);
                }
                v = 0;
            }
        }
        return s.toString();
    }

    private static String str(byte[] b, Tlv t) {
        byte[] s = Arrays.copyOfRange(b, t.start(), t.end());
        if (t.tag() == 0x1e) {
            return new String(s, 0, s.length / 2 * 2, StandardCharsets.UTF_16BE);
        }
        if (t.tag() == 0x14) {
            return new String(s, StandardCharsets.ISO_8859_1);
        }
        return new String(s, StandardCharsets.UTF_8);
    }

    private static LocalDate time(byte[] b, Tlv t) {
        String s = new String(b, t.start(), t.end() - t.start(), StandardCharsets.ISO_8859_1);
        int y;
        String rest;
        if (t.tag() == 0x17) {
            y = Integer.parseInt(s.substring(0, 2));
            y += y < 50 ? 2000 : 1900;
            rest = s.substring(2);
        } else {
            y = Integer.parseInt(s.substring(0, 4));
            rest = s.substring(4);
        }
        return LocalDate.of(y, Integer.parseInt(rest.substring(0, 2)), Integer.parseInt(rest.substring(2, 4)));
    }

    private static String name(byte[] b, Tlv t) {
        List<String> parts = new ArrayList<>();
        for (Tlv set : children(b, t)) {
            for (Tlv atv : children(b, set)) {
                List<Tlv> c = children(b, atv);
                String k = ATTRS.get(oid(b, c.get(0)));
                if (k != null) {
                    parts.add(k + "=" + str(b, c.get(1)));
                }
            }
        }
        Collections.reverse(parts);
        return String.join(", ", parts);
    }

    private static int bitLength(byte[] b, int start, int end) {
        while (start < end && b[start] == 0) {
            start++;
        }
        if (start >= end) {
            return 0;
        }
        return (end - start - 1) * 8 + (32 - Integer.numberOfLeadingZeros(b[start] & 255));
    }

    private static String hex(byte[] b, Tlv t) {
        StringBuilder s = new StringBuilder();
        for (int i = t.start(); i < t.end(); i++) {
            s.append(String.format("%02X", b[i] & 255));
        }
        return s.toString().replaceFirst("^(00)+(?=.)", "");
    }

    /** Parses one DER certificate (findings left empty). */
    public static Cert parse(byte[] b) {
        List<Tlv> top = children(b, tlv(b, 0));
        List<Tlv> tbs = children(b, top.get(0));
        int i = tbs.get(0).tag() == 0xa0 ? 1 : 0;
        Tlv serial = tbs.get(i), issuer = tbs.get(i + 2), subject = tbs.get(i + 4);
        List<Tlv> sig = children(b, tbs.get(i + 1)), validity = children(b, tbs.get(i + 3));
        List<Tlv> spki = children(b, tbs.get(i + 5)), alg = children(b, spki.get(0));
        boolean selfSigned = Arrays.equals(b, subject.start(), subject.end(), b, issuer.start(), issuer.end());
        String keyOid = oid(b, alg.get(0));
        String[] k = KEY_ALGS.get(keyOid);
        String keyAlg = k != null ? k[0] : keyOid;
        Quantum quantum = k == null ? Quantum.UNKNOWN : k[1].equals("pqc") ? Quantum.PQC : Quantum.VULNERABLE;
        int keyBits = 0;
        if (keyAlg.equals("RSA") || keyAlg.equals("RSA-PSS")) {
            Tlv bit = spki.get(1);
            Tlv n = children(b, tlv(b, bit.start() + 1)).get(0);
            keyBits = bitLength(b, n.start(), n.end());
            keyAlg += "-" + keyBits;
        } else if (keyAlg.equals("EC") && alg.size() > 1 && alg.get(1).tag() == 0x06) {
            String curve = oid(b, alg.get(1));
            Object[] cv = CURVES.get(curve);
            if (cv != null) {
                keyAlg = "EC " + cv[0];
                keyBits = (Integer) cv[1];
            } else {
                keyAlg = "EC " + curve;
            }
        }
        String sigOid = oid(b, sig.get(0));
        String[] s = SIG_ALGS.get(sigOid);
        boolean ca = false, serverAuth = false;
        List<String> san = new ArrayList<>();
        for (Tlv t : tbs.subList(i + 6, tbs.size())) {
            if (t.tag() != 0xa3) {
                continue;
            }
            for (Tlv ext : children(b, tlv(b, t.start()))) {
                List<Tlv> e = children(b, ext);
                String id = oid(b, e.get(0));
                Tlv inner = tlv(b, e.get(e.size() - 1).start());
                switch (id) {
                    case "2.5.29.19" -> {
                        List<Tlv> bc = children(b, inner);
                        ca = !bc.isEmpty() && bc.get(0).tag() == 0x01 && b[bc.get(0).start()] != 0;
                    }
                    case "2.5.29.37" -> serverAuth = children(b, inner).stream().anyMatch(o -> oid(b, o).equals(SERVER_AUTH));
                    case "2.5.29.17" -> {
                        for (Tlv g : children(b, inner)) {
                            if (g.tag() == 0x82) {
                                san.add(new String(b, g.start(), g.end() - g.start(), StandardCharsets.ISO_8859_1));
                            }
                        }
                    }
                    default -> { }
                }
            }
        }
        return new Cert(name(b, subject), name(b, issuer), hex(b, serial), time(b, validity.get(0)),
                time(b, validity.get(1)), selfSigned, ca, serverAuth, List.copyOf(san), keyOid, keyAlg, keyBits,
                quantum, s != null ? s[0] : sigOid, s != null ? s[1] : "", List.of());
    }

    /** The findings for one certificate on a given day. */
    public static List<Finding> check(Cert c, LocalDate today) {
        List<Finding> f = new ArrayList<>();
        if (c.notAfter().isBefore(today)) {
            f.add(new Finding(Severity.ERROR, "expired", Map.of("d", c.notAfter().toString())));
        } else if (c.notBefore().isAfter(today)) {
            f.add(new Finding(Severity.WARNING, "not-yet-valid", Map.of("d", c.notBefore().toString())));
        }
        boolean rsa = c.keyAlg().startsWith("RSA");
        if (rsa && c.keyBits() < 2048) {
            f.add(new Finding(Severity.ERROR, "weak-rsa", Map.of("n", String.valueOf(c.keyBits()))));
        }
        if ((c.sigHash().equals("sha1") || c.sigHash().equals("md5")) && !(c.selfSigned() && c.ca())) {
            f.add(new Finding(Severity.ERROR, "weak-hash", Map.of("v", c.sigAlg())));
        }
        switch (c.quantum()) {
            case VULNERABLE -> {
                f.add(new Finding(Severity.WARNING, "quantum", Map.of("v", c.keyAlg())));
                if (c.notAfter().isAfter(END_2035)) {
                    f.add(new Finding(Severity.WARNING, "after-2035", Map.of("d", c.notAfter().toString())));
                } else if (c.notAfter().isAfter(END_2030)) {
                    f.add(new Finding(Severity.WARNING, "after-2030", Map.of("d", c.notAfter().toString())));
                }
                if (rsa && c.keyBits() >= 2048 && c.keyBits() < 3072 && c.notAfter().isAfter(END_2030)) {
                    f.add(new Finding(Severity.WARNING, "rsa-112", Map.of("n", String.valueOf(c.keyBits()))));
                }
                boolean cnsa1 = (rsa && c.keyBits() >= 3072) || c.keyAlg().equals("EC P-384") || c.keyAlg().equals("EC P-521");
                if (!cnsa1) {
                    f.add(new Finding(c.ca() ? Severity.WARNING : Severity.INFO, "cnsa-classic", Map.of("v", c.keyAlg())));
                }
            }
            case PQC -> {
                f.add(new Finding(Severity.INFO, "pqc", Map.of("v", c.keyAlg())));
                if (!CNSA2.contains(c.keyAlg())) {
                    f.add(new Finding(Severity.INFO, "cnsa-pqc", Map.of("v", c.keyAlg())));
                }
            }
            case UNKNOWN -> f.add(new Finding(Severity.WARNING, "unknown-key", Map.of("v", c.keyOid())));
        }
        if (c.serverAuth() && !c.ca()) {
            for (Object[] limit : TLS_LIMITS) {
                LocalDate from = (LocalDate) limit[0];
                if (!c.notBefore().isBefore(from)) {
                    long days = ChronoUnit.DAYS.between(c.notBefore(), c.notAfter());
                    int max = (Integer) limit[1];
                    if (days > max) {
                        f.add(new Finding(Severity.WARNING, "tls-validity",
                                Map.of("n", String.valueOf(days), "max", String.valueOf(max), "d", from.toString())));
                    }
                    break;
                }
            }
        }
        return f;
    }

    private static final Pattern PEM = Pattern.compile(
            "-----BEGIN (?:X509 |TRUSTED )?CERTIFICATE-----([\\s\\S]*?)-----END (?:X509 |TRUSTED )?CERTIFICATE-----");

    /** PEM text (one or more certificates), base64 or DER bytes -> DER blocks. */
    static List<byte[]> blocks(byte[] input) {
        List<byte[]> out = new ArrayList<>();
        if (input.length > 0 && (input[0] & 255) == 0x30) {
            out.add(input);
            return out;
        }
        String text = new String(input, StandardCharsets.ISO_8859_1);
        Matcher m = PEM.matcher(text);
        while (m.find()) {
            byte[] der = b64(m.group(1));
            if (der != null) {
                out.add(der);
            }
        }
        if (out.isEmpty() && text.matches("[\\sA-Za-z0-9+/=]+") && text.trim().length() > 100) {
            byte[] der = b64(text);
            if (der != null) {
                out.add(der);
            }
        }
        return out;
    }

    private static byte[] b64(String s) {
        try {
            return Base64.getDecoder().decode(s.replaceAll("[^A-Za-z0-9+/=]", ""));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Reads up to 50 certificates and checks each one. */
    public static Report analyse(byte[] input, LocalDate today) {
        List<Cert> certs = new ArrayList<>();
        List<Integer> unreadable = new ArrayList<>();
        List<byte[]> blocks = blocks(input);
        for (int i = 0; i < Math.min(50, blocks.size()); i++) {
            try {
                Cert c = parse(blocks.get(i));
                certs.add(new Cert(c.subject(), c.issuer(), c.serial(), c.notBefore(), c.notAfter(), c.selfSigned(),
                        c.ca(), c.serverAuth(), c.san(), c.keyOid(), c.keyAlg(), c.keyBits(), c.quantum(), c.sigAlg(),
                        c.sigHash(), check(c, today)));
            } catch (RuntimeException e) {
                unreadable.add(i + 1);
            }
        }
        return new Report(certs, unreadable);
    }
}
