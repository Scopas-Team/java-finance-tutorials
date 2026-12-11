package fr.scopas.tutorials.doraregister;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Writes broken copies of the sample register to build/crosscheck (one zip per case) with the findings the
 * Java validator gives, so the browser version (scopas-website, scripts/dora-crosscheck.js) can be run on the
 * same packages and compared: both must give exactly the same findings.
 */
class CrossCheckExport {

    record Case(String id, String zipName, String path, String from, String to) {
    }

    static final String NAME = RoiValidatorTest.NAME;

    static final List<Case> CASES = List.of(
            new Case("clean", null, null, null, null),
            new Case("filename", "register 2025.zip", null, null, null),
            new Case("future", NAME.replace("2025-12-31", "2026-12-31") + ".zip", null, null, null),
            new Case("no-report", null, "reports/report.json", null, null),
            new Case("entry", null, "reports/report.json", "dora/4.0/mod", "dora/3.5/mod"),
            new Case("entity", null, "reports/parameters.csv", ".CON", ".IND"),
            new Case("fi-false", null, "reports/FilingIndicators.csv", "B_99.01,true", "B_99.01,false"),
            new Case("fi-unknown", null, "reports/FilingIndicators.csv", "B_99.01,true", "B_99.02,yes"),
            new Case("missing-table", null, "reports/b_07.01.csv", null, null),
            new Case("columns", null, "reports/b_02.01.csv", "c0040,c0050", "c0040,c0040"),
            new Case("row-count", null, "reports/b_02.01.csv", "eba_CU:EUR,300000", "eba_CU:EUR,300,000"),
            new Case("dup-key", null, "reports/b_02.01.csv", "C-2024-007,eba_CO:x2", "C-2023-001,eba_CO:x2"),
            new Case("formats", null, "reports/b_02.02.csv", "2023-04-01,2028-03-31,,180,365,eba_GA:FR",
                    "01/04/2023,2023-03-31,,6 mois,-365,FR"),
            new Case("lei", null, "reports/b_01.02.csv", "EXEMPLEBANQUESA00123,Banque", "EXEMPLEBANQUESA00124,Banque"),
            new Case("links", null, "reports/b_02.02.csv", "IG-2022-001,EXEMPLEBANQUESA00123,EXEMPLESERVICES00357,eba_qCO:qx2000,F-PAI",
                    "IG-2022-002,EXEMPLEBANQUESA00123,EXEMPLESERVICES00357,eba_qCO:qx2003,F-XYZ"),
            new Case("business", null, "reports/b_01.02.csv", "eba_CU:EUR,48500000000", ",-5"),
            new Case("subsequent", null, "reports/b_02.01.csv", "eba_CO:x3,C-2024-007", "eba_CO:x3,"),
            new Case("rank", null, "reports/b_05.02.csv", ",2,EXEMPLECLOUDEU000479,eba_qCO:qx2000", ",0,EXEMPLECLOUDEU000479,"),
            new Case("subst", null, "reports/b_07.01.csv", "eba_ZZ:x960,eba_ZZ:x964", "eba_ZZ:x959,"),
            new Case("provider", null, "reports/b_05.01.csv", "EXEMPLECLOUDEU000479,eba_qCO:qx2000,,", "EXEMPLECLOUDEU000479,eba_qCO:qx2003,X1,"),
            new Case("branch", null, "reports/b_04.01.csv", "eba_ZZ:x838,BR-BE-01", "eba_ZZ:x838,"),
            new Case("quote", null, "reports/b_06.01.csv", "Paiements et virements", "\"Paiements et virements"),
            new Case("latin1", null, "reports/b_01.01.csv", "Banque Exemple SA", "Société Exemple"));

    @Test
    void export() throws IOException, URISyntaxException {
        Path dir = Path.of(RoiValidatorTest.class.getResource("/sample/" + NAME).toURI());
        Map<String, byte[]> sample = RoiPackage.read(dir).files();
        Path out = Path.of("build", "crosscheck");
        Files.createDirectories(out);
        RoiSpec spec = RoiSpec.load();
        for (Case c : CASES) {
            Map<String, byte[]> files = new LinkedHashMap<>(sample);
            if (c.path() != null) {
                if (c.from() == null) {
                    files.remove(c.path());
                } else {
                    String s = new String(sample.get(c.path()), StandardCharsets.UTF_8);
                    assertThat(s).as(c.id()).contains(c.from());
                    String changed = s.replace(c.from(), c.to());
                    files.put(c.path(), c.id().equals("latin1") ? changed.getBytes(StandardCharsets.ISO_8859_1)
                            : changed.getBytes(StandardCharsets.UTF_8));
                }
            }
            String zipName = c.zipName() != null ? c.zipName() : NAME + ".zip";
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
                for (Map.Entry<String, byte[]> e : files.entrySet()) {
                    zip.putNextEntry(new ZipEntry(NAME + "/" + e.getKey()));
                    zip.write(e.getValue());
                    zip.closeEntry();
                }
            }
            RoiValidator.Report r = RoiValidator.validate(RoiPackage.readZip(zipName, bytes.toByteArray()), spec,
                    LocalDate.of(2026, 3, 15));
            Path caseDir = out.resolve(c.id());
            Files.createDirectories(caseDir);
            Files.write(caseDir.resolve(zipName), bytes.toByteArray());
            List<String> keys = new ArrayList<>(r.findings().stream().map(Finding::key).toList());
            Files.write(caseDir.resolve("expected.txt"), keys);
            if (!c.id().equals("clean")) {
                assertThat(keys).as(c.id()).isNotEmpty();
            }
        }
    }
}
