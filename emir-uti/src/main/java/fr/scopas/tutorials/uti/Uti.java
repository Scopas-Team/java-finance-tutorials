package fr.scopas.tutorials.uti;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Checks an EMIR Refit UTI (Unique Transaction Identifier, field 2.1) the way trade repositories do.
 *
 * <ul>
 *   <li>ESMA validation rule EMIR-VR-2001-01: up to 52 alphanumeric characters; ":", ".", "-" and "_" are allowed,
 *       but not first or last.</li>
 *   <li>EMIR-VR-2001-02: for action types NEWT and POSC, only A-Z and 0-9.</li>
 *   <li>Implementing Regulation (EU) 2022/1860, Article 7(2): a UTI is the LEI of the entity that generated it,
 *       followed by a code of up to 32 characters. Trade repositories do not reject a UTI on this, so it is a warning,
 *       checked for new trades and positions only (older UTIs keep their pre-Refit format).</li>
 * </ul>
 *
 * Same rules as the free EMIR UTI checker on https://scopas.fr/en/tools/emir-uti-checker/.
 */
public final class Uti {

    /** OK: accepted; WARNING: accepted by the trade repository but not in the Article 7 format; ERROR: rejected. */
    public enum Status { OK, WARNING, ERROR }

    /** One checked UTI: the value (outer spaces removed), its status and the codes of what was found. */
    public record Result(String uti, Status status, List<String> findings) {
    }

    public static final String EMPTY = "EMPTY";
    public static final String LENGTH = "EMIR-VR-2001-01-LENGTH";
    public static final String CHARACTERS = "EMIR-VR-2001-01-CHARS";
    public static final String EDGE = "EMIR-VR-2001-01-EDGE";
    public static final String NEW_TRADE_CHARACTERS = "EMIR-VR-2001-02";
    public static final String LEI_PREFIX = "ITS-7-2-LEI";
    public static final String NO_CODE = "ITS-7-2-CODE";
    public static final String DUPLICATE = "DUPLICATE";

    private static final BigInteger NINETY_SEVEN = BigInteger.valueOf(97);

    private Uti() {
    }

    /**
     * @param raw the UTI as reported
     * @param newTradeOrPosition true for action types NEWT and POSC, false for MODI, CORR, TERM, EROR, REVI, VALU
     */
    public static Result check(String raw, boolean newTradeOrPosition) {
        String uti = raw == null ? "" : raw.strip();
        List<String> findings = new ArrayList<>();
        if (uti.isEmpty()) {
            findings.add(EMPTY);
            return new Result(uti, Status.ERROR, findings);
        }
        if (uti.length() > 52) {
            findings.add(LENGTH);
        }
        if (!uti.matches("[A-Za-z0-9:.\\-_]+")) {
            findings.add(CHARACTERS);
        }
        if (isSpecial(uti.charAt(0)) || isSpecial(uti.charAt(uti.length() - 1))) {
            findings.add(EDGE);
        }
        if (newTradeOrPosition && !uti.matches("[A-Z0-9]+")) {
            findings.add(NEW_TRADE_CHARACTERS);
        }
        if (newTradeOrPosition) {
            if (uti.length() < 20 || !isValidLei(uti.substring(0, 20))) {
                findings.add(LEI_PREFIX);
            } else if (uti.length() == 20) {
                findings.add(NO_CODE);
            }
        }
        return new Result(uti, status(findings), findings);
    }

    /** Checks a list, one UTI per entry; a UTI already seen earlier in the list gets DUPLICATE. Blank entries are skipped. */
    public static List<Result> checkAll(List<String> utis, boolean newTradeOrPosition) {
        List<Result> results = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String raw : utis) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            Result r = check(raw, newTradeOrPosition);
            if (!seen.add(r.uti())) {
                List<String> findings = new ArrayList<>(r.findings());
                findings.add(DUPLICATE);
                r = new Result(r.uti(), status(findings), findings);
            }
            results.add(r);
        }
        return results;
    }

    private static Status status(List<String> findings) {
        if (findings.stream().anyMatch(f -> f.equals(EMPTY) || f.startsWith("EMIR-VR"))) {
            return Status.ERROR;
        }
        return findings.isEmpty() ? Status.OK : Status.WARNING;
    }

    private static boolean isSpecial(char c) {
        return c == ':' || c == '.' || c == '-' || c == '_';
    }

    /** ISO 17442: 18 letters or digits, then 2 check digits (ISO 7064 MOD 97-10). */
    public static boolean isValidLei(String lei) {
        return lei.matches("[A-Z0-9]{18}[0-9]{2}") && mod97(lei) == 1;
    }

    static int mod97(String s) {
        StringBuilder digits = new StringBuilder();
        for (char c : s.toCharArray()) {
            digits.append(Character.isDigit(c) ? c - '0' : c - 'A' + 10);
        }
        return new BigInteger(digits.toString()).mod(NINETY_SEVEN).intValue();
    }

    /**
     * Builds a UTI from the LEI of the generating entity and an internal reference (a trade number, for example):
     * the reference is put in capitals and stripped of anything but A-Z and 0-9, and must then hold 1 to 32 characters.
     * Keeping it unique is the generating entity's job.
     */
    public static String generate(String lei, String reference) {
        String l = lei == null ? "" : lei.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        if (!isValidLei(l)) {
            throw new IllegalArgumentException("not a valid LEI: " + lei);
        }
        String code = reference == null ? "" : reference.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (code.isEmpty() || code.length() > 32) {
            throw new IllegalArgumentException("the code after the LEI needs 1 to 32 letters or digits, got " + code.length());
        }
        return l + code;
    }

    /**
     * Article 7(3) tie-break: reverse the characters of each LEI and sort; the first one generates the UTI.
     * Sorting is by character code, so digits come before letters.
     */
    public static String firstByReversedLei(String leiA, String leiB) {
        String a = new StringBuilder(leiA).reverse().toString();
        String b = new StringBuilder(leiB).reverse().toString();
        return a.compareTo(b) <= 0 ? leiA : leiB;
    }

    public static void main(String[] args) {
        List<String> utis = args.length > 0 ? List.of(args)
                : List.of("969500WP61NBK098AC47TRADE000123", "969500wp61nbk098ac47trade000123", "LEGACY.UTI-2019_01");
        for (Result r : checkAll(utis, true)) {
            System.out.println(r.status() + "  " + r.uti() + "  " + r.findings());
        }
        System.out.println("Generated: " + generate("969500WP61NBK098AC47", "trade-000123"));
        System.out.println("Tie-break: " + firstByReversedLei("969500WP61NBK098AC47", "R0MUWSFPU8MPRO8K5P83") + " generates");
    }
}
