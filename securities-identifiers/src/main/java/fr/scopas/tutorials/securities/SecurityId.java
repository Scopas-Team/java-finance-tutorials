package fr.scopas.tutorials.securities;

import java.util.Locale;

/**
 * Check digits of the three common securities identifiers, and the conversions between them.
 * <ul>
 *   <li>ISIN (ISO 6166), 12 characters: country, 9-character national code, Luhn check digit on the letters-as-numbers.</li>
 *   <li>CUSIP, 9 characters: the North American code; a US ISIN is "US" + CUSIP + check digit.</li>
 *   <li>SEDOL, 7 characters: the London Stock Exchange code; a UK ISIN is often "GB00" + SEDOL + check digit.</li>
 * </ul>
 * Same rules as the free checker on https://scopas.fr/en/tools/isin-cusip-sedol-checker/.
 */
public final class SecurityId {

    public enum Type { ISIN, CUSIP, SEDOL, UNKNOWN }

    private SecurityId() {
    }

    static int value(char c) {
        return Character.isDigit(c) ? c - '0' : c - 'A' + 10;
    }

    public static String normalise(String input) {
        return input.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    /** Luhn on the digits obtained by writing each letter as a number (A = 10 ... Z = 35). */
    public static char isinCheckDigit(String first11) {
        StringBuilder digits = new StringBuilder();
        for (char c : first11.toCharArray()) {
            digits.append(value(c));
        }
        int sum = 0;
        boolean twice = true; // from the right, the last digit is doubled
        for (int i = digits.length() - 1; i >= 0; i--) {
            int n = digits.charAt(i) - '0';
            if (twice) {
                n *= 2;
                if (n > 9) {
                    n -= 9;
                }
            }
            sum += n;
            twice = !twice;
        }
        return (char) ('0' + (10 - sum % 10) % 10);
    }

    /** Characters in even positions (2nd, 4th...) are doubled; the digits of each value are added up. */
    public static char cusipCheckDigit(String first8) {
        int sum = 0;
        for (int i = 0; i < 8; i++) {
            char c = first8.charAt(i);
            int v = switch (c) {
                case '*' -> 36;
                case '@' -> 37;
                case '#' -> 38;
                default -> value(c);
            };
            if (i % 2 == 1) {
                v *= 2;
            }
            sum += v / 10 + v % 10;
        }
        return (char) ('0' + (10 - sum % 10) % 10);
    }

    /** A sum weighted by 1, 3, 1, 7, 3, 9. */
    public static char sedolCheckDigit(String first6) {
        int[] weights = {1, 3, 1, 7, 3, 9};
        int sum = 0;
        for (int i = 0; i < 6; i++) {
            sum += value(first6.charAt(i)) * weights[i];
        }
        return (char) ('0' + (10 - sum % 10) % 10);
    }

    public static Type type(String input) {
        String s = normalise(input);
        if (s.matches("[A-Z]{2}[A-Z0-9]{9}[0-9]")) {
            return Type.ISIN;
        }
        if (s.matches("[0-9]{3}[A-Z0-9*@#]{5}[0-9]")) {
            return Type.CUSIP;
        }
        if (s.matches("[0-9B-DF-HJ-NP-TV-Z]{6}[0-9]")) { // no vowels
            return Type.SEDOL;
        }
        return Type.UNKNOWN;
    }

    /** True if the code has a known shape and a correct check digit. */
    public static boolean isValid(String input) {
        String s = normalise(input);
        char last = s.isEmpty() ? ' ' : s.charAt(s.length() - 1);
        return switch (type(s)) {
            case ISIN -> isinCheckDigit(s.substring(0, 11)) == last;
            case CUSIP -> cusipCheckDigit(s.substring(0, 8)) == last;
            case SEDOL -> sedolCheckDigit(s.substring(0, 6)) == last;
            case UNKNOWN -> false;
        };
    }

    /** "US" or "CA" + the CUSIP + the ISIN check digit. */
    public static String cusipToIsin(String cusip, String country) {
        String body = normalise(country) + normalise(cusip);
        return body + isinCheckDigit(body);
    }

    /** "GB00" + the SEDOL + the ISIN check digit, the usual form for UK securities. */
    public static String sedolToIsin(String sedol) {
        String body = "GB00" + normalise(sedol);
        return body + isinCheckDigit(body);
    }

    public static void main(String[] args) {
        String[] codes = args.length > 0 ? args : new String[] {"FR0000120271", "US0378331005", "037833100", "B0YBKJ7", "FR0000120272"};
        for (String code : codes) {
            System.out.printf("%-14s %-7s %s%n", code, type(code), isValid(code) ? "valid" : "invalid");
        }
    }
}
