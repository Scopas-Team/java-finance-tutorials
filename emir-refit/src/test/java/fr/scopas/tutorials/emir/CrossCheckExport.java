package fr.scopas.tutorials.emir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * Writes test cases and the Java answers to build/crosscheck so that the browser version of the tool
 * (public/js/emir-check.js on scopas.fr) can be compared with them: node scripts/emir-crosscheck.js must report that
 * every case matches. Each case is one of the two samples with one to three random changes (a value replaced by one
 * from a pool of likely mistakes, an element removed, duplicated or moved, an action changed, the XML broken).
 * caseNNNN.xml is the input, caseNNNN.txt the Java summary.
 */
class CrossCheckExport {

    static final int CASES = 3000;
    static final Pattern LEAF = Pattern.compile("<(\\w+)( [^>]*)?>([^<]*)</\\1>");
    static final Pattern BLOCK = Pattern.compile("(?s)<(Valtn|CtrctData|NtnlAmt|Optn|IntrstRate|Ccy|TradConf|TradClr|PdctId|UndrlygInstrm|DrctnOrSd|Ntr|OthrCtrPty|MstrAgrmt|DerivEvt|CollPrtflCd)>.*?</\\1>");
    static final String[] POOL = {
        "", " ", "true", "false", "TRUE", "XXX", "EUR", "USD", "eur", "0", "-1", "-0.5", "1.5", "0.00001", "1.123456789012345678901",
        "12345678901234567890123456", "2026-02-30", "2026-12-14", "1949-12-31", "2014-02-11", "2031-12-16", "2026-12-14T10:15:00Z",
        "2026-12-14T25:00:00Z", "2026-12-14 10:15:00", "2026-12-16T09:00:00.123Z", "1999", "2002", "1899",
        "969500SCOPASDEMO0180", "969500SCOPASDEMO0181", "969500SCOPASDEMO0277", "969500SCOPASDEMOCC06", "R0MUWSFPU8MPRO8K5P83",
        "FR00SCOPAS13", "FR00SCOPAS14", "FR0000120271", "QZSCOPAS0001", "XXXX", "XOFF", "BILT", "XPAR",
        "NEWT", "TRAD", "NOVA", "COMP", "INCP", "ETRM", "CLRG", "ALOC", "EXER", "TCTN", "PSTN",
        "SWAP", "OPTN", "FORW", "FUTR", "CFDS", "SWPT", "OTHR", "INTR", "CURR", "EQUI", "CRDT", "COMM",
        "CASH", "PHYS", "OPTL", "ECNF", "YCNF", "NCNF", "TRUE", "FLSE", "UKWN", "ISDA", "BIAG", "MTMA", "CCPV",
        "BYER", "SLLR", "MAKE", "TAKE", "CDTI", "INVF", "C", "K", "Z", "SRCCSP", "XXCCSP", "JFTXFP",
        "969500SCOPASDEMO0180IRS2026121400001", "969500scopasdemo0180-irs-1", "-UTI", "UTI_", "A".repeat(53),
        "PORTFOLIO001", "portfolio-1", "EUR-ESTR-OIS-COMPOUND", "YEAR", "DAIL", "ADHO", "A004", "NARR", "1", "999", "1000",
        "&amp;", "a&lt;b", "PTRR", "PWOS", "PWAS", "NORE", "NOAP", "AGRI", "NRGY"
    };
    static final String[] ACTIONS = {"New", "Mod", "Crrctn", "Termntn", "PosCmpnt", "ValtnUpd", "Err", "Rvv", "Cmprssn", "Othr", "Foo"};

    @Test
    void export() throws IOException {
        Path dir = Path.of("build", "crosscheck");
        Files.createDirectories(dir);
        try (var old = Files.list(dir)) {
            for (Path p : old.toList()) Files.delete(p);
        }
        EmirRefitValidator v = EmirRefitValidator.withBundledRules();
        String[] samples = {EmirRefitValidatorTest.sample("emir-refit-exemple.xml"), EmirRefitValidatorTest.sample("emir-refit-erreurs.xml")};
        Random rnd = new Random(20261215L);
        for (int n = 0; n < CASES; n++) {
            String xml = samples[n % 2];
            int changes = 1 + rnd.nextInt(3);
            for (int c = 0; c < changes; c++) xml = mutate(xml, rnd);
            String name = String.format("case%04d", n);
            Files.writeString(dir.resolve(name + ".xml"), xml, StandardCharsets.UTF_8);
            Files.writeString(dir.resolve(name + ".txt"), EmirRefitValidator.summary(v.validate(xml)), StandardCharsets.UTF_8);
        }
        for (int s = 0; s < samples.length; s++) {
            Files.writeString(dir.resolve("sample" + s + ".xml"), samples[s], StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("sample" + s + ".txt"), EmirRefitValidator.summary(v.validate(samples[s])), StandardCharsets.UTF_8);
        }
    }

    static String mutate(String xml, Random rnd) {
        int kind = rnd.nextInt(100);
        if (kind < 55) {                                   // replace a leaf value
            List<int[]> spots = spots(LEAF, xml, 3);
            if (spots.isEmpty()) return xml;
            int[] s = spots.get(rnd.nextInt(spots.size()));
            return xml.substring(0, s[0]) + POOL[rnd.nextInt(POOL.length)] + xml.substring(s[1]);
        }
        if (kind < 70) {                                   // remove a leaf element
            List<int[]> spots = spots(LEAF, xml, 0);
            if (spots.isEmpty()) return xml;
            int[] s = spots.get(rnd.nextInt(spots.size()));
            return xml.substring(0, s[0]) + xml.substring(s[1]);
        }
        if (kind < 78) {                                   // remove a block
            List<int[]> spots = spots(BLOCK, xml, 0);
            if (spots.isEmpty()) return xml;
            int[] s = spots.get(rnd.nextInt(spots.size()));
            return xml.substring(0, s[0]) + xml.substring(s[1]);
        }
        if (kind < 84) {                                   // duplicate a leaf element
            List<int[]> spots = spots(LEAF, xml, 0);
            if (spots.isEmpty()) return xml;
            int[] s = spots.get(rnd.nextInt(spots.size()));
            String el = xml.substring(s[0], s[1]);
            return xml.substring(0, s[1]) + el + xml.substring(s[1]);
        }
        if (kind < 90) {                                   // move a leaf after the next one
            List<int[]> spots = spots(LEAF, xml, 0);
            if (spots.size() < 2) return xml;
            int i = rnd.nextInt(spots.size() - 1);
            int[] a = spots.get(i), b = spots.get(i + 1);
            return xml.substring(0, a[0]) + xml.substring(b[0], b[1]) + xml.substring(a[1], b[0]) + xml.substring(a[0], a[1]) + xml.substring(b[1]);
        }
        if (kind < 95) {                                   // change the action of one report
            Matcher m = Pattern.compile("(?s)<(New|Mod|Crrctn|Termntn|PosCmpnt|ValtnUpd|Err|Rvv)>(.*?)</\\1>").matcher(xml);
            List<String[]> found = new ArrayList<>();
            List<int[]> where = new ArrayList<>();
            while (m.find()) { found.add(new String[] {m.group(1), m.group(2)}); where.add(new int[] {m.start(), m.end()}); }
            if (found.isEmpty()) return xml;
            int i = rnd.nextInt(found.size());
            String to = ACTIONS[rnd.nextInt(ACTIONS.length)];
            return xml.substring(0, where.get(i)[0]) + "<" + to + ">" + found.get(i)[1] + "</" + to + ">" + xml.substring(where.get(i)[1]);
        }
        // break the XML
        int at = rnd.nextInt(xml.length());
        String[] junk = {"<", "</Foo>", "<Bar>", "&", "&#x110000;", "<!--", "<![CDATA[x]]>", "\"", "'"};
        return xml.substring(0, at) + junk[rnd.nextInt(junk.length)] + xml.substring(at);
    }

    /** Spans of the matches: group 3 (the leaf value) when group = 3, else the whole match. */
    static List<int[]> spots(Pattern p, String xml, int group) {
        List<int[]> out = new ArrayList<>();
        Matcher m = p.matcher(xml);
        while (m.find()) out.add(group == 0 ? new int[] {m.start(), m.end()} : new int[] {m.start(group), m.end(group)});
        return out;
    }
}
