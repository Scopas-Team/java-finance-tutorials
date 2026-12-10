package fr.scopas.tutorials.lei;

import java.math.BigInteger;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * Legal Entity Identifier (ISO 17442): 20 characters, the last two are check digits (ISO 7064 MOD 97-10, as for IBANs).
 * Same rules as the free LEI checker on https://scopas.fr/en/tools/lei-checker/.
 */
public final class Lei {

    private static final BigInteger NINETY_SEVEN = BigInteger.valueOf(97);

    private Lei() {
    }

    /** Removes spaces and puts letters in capitals. */
    public static String normalise(String input) {
        return input.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    /** Letters become numbers (A = 10 ... Z = 35), then the whole number modulo 97 must be 1. */
    public static boolean isValid(String input) {
        String lei = normalise(input);
        return lei.matches("[A-Z0-9]{18}[0-9]{2}") && mod97(lei) == 1;
    }

    /** The two check digits of an 18-character prefix. */
    public static String checkDigits(String first18) {
        String prefix = normalise(first18);
        if (!prefix.matches("[A-Z0-9]{18}")) {
            throw new IllegalArgumentException("an LEI prefix has 18 letters or digits: " + first18);
        }
        return String.format("%02d", 98 - mod97(prefix + "00"));
    }

    static int mod97(String s) {
        StringBuilder digits = new StringBuilder();
        for (char c : s.toCharArray()) {
            digits.append(Character.isDigit(c) ? c - '0' : c - 'A' + 10);
        }
        return new BigInteger(digits.toString()).mod(NINETY_SEVEN).intValue();
    }

    /**
     * The public GLEIF record (JSON:API) of an LEI: legal name, entity status, registration status and next renewal date.
     * No key needed. Check the format first: GLEIF answers 404 for an unknown LEI.
     */
    public static String gleifRecord(HttpClient client, String lei) throws java.io.IOException, InterruptedException {
        String url = "https://api.gleif.org/api/v1/lei-records/" + URLEncoder.encode(normalise(lei), StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("Accept", "application/vnd.api+json")
                .timeout(Duration.ofSeconds(10))
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new java.io.IOException("GLEIF answered " + response.statusCode() + " for " + lei);
        }
        return response.body();
    }

    public static void main(String[] args) throws Exception {
        String lei = args.length > 0 ? args[0] : "969500WP61NBK098AC47";
        System.out.println(lei + (isValid(lei) ? " has valid check digits" : " is NOT a valid LEI"));
        if (isValid(lei)) {
            try (HttpClient client = HttpClient.newHttpClient()) {
                String json = gleifRecord(client, lei);
                System.out.println(json.length() > 400 ? json.substring(0, 400) + "..." : json);
            }
        }
    }
}
