package fr.scopas.tutorials.iban;

import java.util.Map;

/**
 * IBAN validation (ISO 13616): country length, then the mod-97 check of ISO 7064.
 * Same rules as the free IBAN checker on https://scopas.fr/dev/outil-iban/.
 */
public final class Iban {

    /** IBAN length per country (SWIFT IBAN registry); a subset, extend as needed. */
    static final Map<String, Integer> LENGTHS = Map.ofEntries(
            Map.entry("AT", 20), Map.entry("BE", 16), Map.entry("CH", 21), Map.entry("CY", 28),
            Map.entry("CZ", 24), Map.entry("DE", 22), Map.entry("DK", 18), Map.entry("EE", 20),
            Map.entry("ES", 24), Map.entry("FI", 18), Map.entry("FR", 27), Map.entry("GB", 22),
            Map.entry("GR", 27), Map.entry("HR", 21), Map.entry("HU", 28), Map.entry("IE", 22),
            Map.entry("IS", 26), Map.entry("IT", 27), Map.entry("LI", 21), Map.entry("LT", 20),
            Map.entry("LU", 20), Map.entry("LV", 21), Map.entry("MC", 27), Map.entry("MT", 31),
            Map.entry("NL", 18), Map.entry("NO", 15), Map.entry("PL", 28), Map.entry("PT", 25),
            Map.entry("RO", 24), Map.entry("SE", 24), Map.entry("SI", 19), Map.entry("SK", 24),
            Map.entry("SM", 27), Map.entry("VA", 22));

    public enum Result { VALID, BAD_FORMAT, UNKNOWN_COUNTRY, BAD_LENGTH, BAD_CHECK_DIGITS }

    private Iban() {
    }

    /** Removes spaces and puts letters in capitals: "fr76 3000 ..." becomes "FR763000...". */
    public static String normalise(String input) {
        return input.replaceAll("\\s+", "").toUpperCase(java.util.Locale.ROOT);
    }

    public static Result check(String input) {
        String iban = normalise(input);
        if (!iban.matches("[A-Z]{2}[0-9]{2}[A-Z0-9]{1,30}")) {
            return Result.BAD_FORMAT;
        }
        Integer length = LENGTHS.get(iban.substring(0, 2));
        if (length == null) {
            return Result.UNKNOWN_COUNTRY;
        }
        if (iban.length() != length) {
            return Result.BAD_LENGTH;
        }
        return mod97(iban.substring(4) + iban.substring(0, 4)) == 1 ? Result.VALID : Result.BAD_CHECK_DIGITS;
    }

    /** The two check digits for a country and a national account number (BBAN). */
    public static String checkDigits(String country, String bban) {
        int remainder = mod97(normalise(bban) + country.toUpperCase(java.util.Locale.ROOT) + "00");
        return String.format("%02d", 98 - remainder);
    }

    /**
     * Mod 97 of the number obtained by replacing each letter by two digits (A = 10 ... Z = 35).
     * The number has up to 70 digits: it is reduced digit by digit, so a long or a BigInteger is not needed.
     */
    static int mod97(String s) {
        int remainder = 0;
        for (int i = 0; i < s.length(); i++) {
            int value = Character.getNumericValue(s.charAt(i)); // '0'..'9' -> 0..9, 'A'..'Z' -> 10..35
            remainder = (value < 10 ? remainder * 10 : remainder * 100) + value;
            remainder %= 97;
        }
        return remainder;
    }
}
