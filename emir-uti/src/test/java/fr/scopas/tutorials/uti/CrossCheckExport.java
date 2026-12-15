package fr.scopas.tutorials.uti;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import fr.scopas.tutorials.uti.UtiWaterfall.ThirdCountry;
import fr.scopas.tutorials.uti.UtiWaterfall.Trade;
import fr.scopas.tutorials.uti.UtiWaterfall.Type;

/**
 * Writes the Java answers to build/crosscheck so that the browser version of the tool (public/js/uti-check.js on
 * scopas.fr) can be compared with them: node scripts/uti-crosscheck.js must report that every case matches.
 * checks.tsv: UTI, action (N = NEWT/POSC, O = other), status, findings. waterfall.tsv: every combination of answers.
 */
class CrossCheckExport {

    static final String SEB = "969500WP61NBK098AC47";
    static final String BNP = "R0MUWSFPU8MPRO8K5P83";

    static final List<String> UTIS = List.of(
            SEB + "TRADE000123", SEB + "trade000123", SEB, SEB + "A".repeat(32), SEB + "A".repeat(33),
            "969500WP61NBK098AC48TRADE1", "LEGACY.UTI-2019_01:A", "-LEGACY", "LEGACY_", ".", "A", "a",
            SEB + " 123", SEB + "/123", SEB + "é", "ABC123", BNP + "0000000000000000000000000000000Z", "969500WP61NBK098AC4",
            "E02AA000000000000000000000000000000000000000000000001", "1234567890123456789012345678901234567890123456789012");

    @Test
    void export() throws IOException {
        Path dir = Path.of("build", "crosscheck");
        Files.createDirectories(dir);

        List<String> checks = new ArrayList<>();
        for (boolean newTrade : new boolean[] {true, false}) {
            for (Uti.Result r : Uti.checkAll(UTIS, newTrade)) {
                checks.add(r.uti() + "\t" + (newTrade ? "N" : "O") + "\t" + r.status() + "\t" + String.join(",", r.findings()));
            }
        }
        Files.write(dir.resolve("checks.tsv"), checks);

        List<String> rows = new ArrayList<>();
        String[][] leiPairs = {{SEB, BNP}, {BNP, SEB}, {"", BNP}};
        for (boolean cleared : new boolean[] {false, true}) {
            for (boolean twoCcps : new boolean[] {false, true}) {
                for (boolean venue : new boolean[] {false, true}) {
                    for (ThirdCountry tc : ThirdCountry.values()) {
                        for (boolean confirmed : new boolean[] {false, true}) {
                            for (boolean singleTr : new boolean[] {false, true}) {
                                for (boolean agreed : new boolean[] {false, true}) {
                                    for (Type a : Type.values()) {
                                        for (Type b : Type.values()) {
                                            for (String[] leis : leiPairs) {
                                                Trade t = new Trade(cleared, twoCcps, venue, tc, confirmed, singleTr, agreed, a, b, leis[0], leis[1]);
                                                UtiWaterfall.Decision d = UtiWaterfall.whoGenerates(t);
                                                rows.add(String.join("\t", bit(cleared), bit(twoCcps), bit(venue), tc.name(), bit(confirmed),
                                                        bit(singleTr), bit(agreed), a.name(), b.name(), leis[0], leis[1], d.who().name(), d.rule()));
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Files.write(dir.resolve("waterfall.tsv"), rows);

        List<String> generated = new ArrayList<>();
        String[][] inputs = {{SEB, "trade-000123"}, {" 969500wp61nbk098ac47 ", "x"}, {SEB, "A".repeat(32)}, {SEB, "A".repeat(33)},
                {SEB, "---"}, {"969500WP61NBK098AC48", "X"}, {BNP, "Swap 2026/12/14 #42"}};
        for (String[] in : inputs) {
            String out;
            try {
                out = Uti.generate(in[0], in[1]);
            } catch (IllegalArgumentException e) {
                out = "ERROR";
            }
            generated.add(in[0] + "\t" + in[1] + "\t" + out);
        }
        Files.write(dir.resolve("generate.tsv"), generated);
    }

    private static String bit(boolean b) {
        return b ? "1" : "0";
    }
}
