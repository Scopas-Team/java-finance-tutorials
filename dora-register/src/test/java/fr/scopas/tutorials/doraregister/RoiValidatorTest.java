package fr.scopas.tutorials.doraregister;

import fr.scopas.tutorials.doraregister.Finding.Severity;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class RoiValidatorTest {

    static final String NAME = "EXEMPLEBANQUESA00123.CON_FR_DORA010100_DORA_2025-12-31_20260310093000000";
    static final LocalDate TODAY = LocalDate.of(2026, 3, 15);
    static RoiSpec spec;
    static Map<String, byte[]> sample;

    @BeforeAll
    static void load() throws IOException, URISyntaxException {
        spec = RoiSpec.load();
        Path dir = Path.of(RoiValidatorTest.class.getResource("/sample/" + NAME).toURI());
        sample = RoiPackage.read(dir).files();
    }

    /** The sample as a zip named like an EBA package, with one file replaced (or removed when content is null). */
    static RoiValidator.Report check(String path, String content) throws IOException {
        return check(NAME + ".zip", path, content);
    }

    static RoiValidator.Report check(String zipName, String path, String content) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>(sample);
        if (path != null) {
            if (content == null) {
                files.remove(path);
            } else {
                files.put(path, content.getBytes(StandardCharsets.UTF_8));
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(NAME + "/" + e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
        return RoiValidator.validate(RoiPackage.readZip(zipName, bytes.toByteArray()), spec, TODAY);
    }

    /** The sample file with one text replaced; fails if the text is not there, so a typo cannot pass silently. */
    static String edit(String path, String from, String to) {
        String s = new String(sample.get(path), StandardCharsets.UTF_8);
        assertThat(s).contains(from);
        return s.replaceFirst(java.util.regex.Pattern.quote(from), java.util.regex.Matcher.quoteReplacement(to));
    }

    static List<String> keys(RoiValidator.Report r) {
        return r.findings().stream().map(Finding::key).toList();
    }

    @Test
    void sampleRegisterIsClean() throws IOException {
        RoiValidator.Report r = check(null, null);
        assertThat(r.findings()).isEmpty();
        assertThat(r.acceptable()).isTrue();
        assertThat(r.rows()).containsEntry("B_02.02", 4).containsEntry("B_05.01", 4).hasSize(15);
    }

    @Test
    void specMatchesTheRegulation() {
        assertThat(spec.tables()).hasSize(15);
        assertThat(spec.tables().values().stream().mapToInt(t -> t.columns().size()).sum()).isEqualTo(101);
        assertThat(spec.table("B_06.01").columns().get("c0050").itsCode()).isEqualTo("B_06.01.0060");
        assertThat(spec.list("SERVICE")).hasSize(19).containsKey("eba_TA:S19");
        assertThat(spec.list("COUNTRY")).containsKeys("eba_GA:FR", "eba_GA:LU");
    }

    @Test
    void leiCheckDigits() {
        assertThat(RoiValidator.lei("EXEMPLEBANQUESA00123")).isTrue();
        assertThat(RoiValidator.lei("EXEMPLEBANQUESA00124")).isFalse();
        assertThat(RoiValidator.lei("EXEMPLE")).isFalse();
    }

    @Test
    void fileName() throws IOException {
        assertThat(keys(check("register.zip", null, null))).contains("BLOCKING|105||0|");
        assertThat(keys(check("register 2025.zip", null, null))).contains("BLOCKING|104||0|");
        assertThat(keys(check(NAME.replace("2025-12-31", "2026-12-31") + ".zip", null, null)))
                .contains("BLOCKING|111||0|", "BLOCKING|320||0|");
    }

    @Test
    void packageFiles() throws IOException {
        assertThat(keys(check("reports/report.json", null))).contains("BLOCKING|701||0|");
        assertThat(keys(check("META-INF/reportPackage.json", null))).contains("BLOCKING|reportPackage||0|");
        assertThat(keys(check("reports/report.json", "{\"documentInfo\":{}}"))).contains("BLOCKING|505||0|");
        assertThat(keys(check("reports/b_07.01.csv", null))).contains("BLOCKING|808|B_07.01|0|");
        assertThat(keys(check("reports/b_08.01.csv", "c0010\r\n"))).contains("BLOCKING|720||0|");
    }

    @Test
    void parametersAndFilingIndicators() throws IOException {
        assertThat(keys(check("reports/parameters.csv", edit("reports/parameters.csv", "rs:EXEMPLEBANQUESA00123.CON", "rs:EXEMPLEBANQUESA00123.IND"))))
                .contains("BLOCKING|714||0|");
        assertThat(keys(check("reports/parameters.csv", edit("reports/parameters.csv", "name,value", "nom,valeur"))))
                .contains("BLOCKING|723||0|");
        String fi = "reports/FilingIndicators.csv";
        assertThat(keys(check(fi, edit(fi, "B_99.01,true", "B_99.01,false")))).contains("BLOCKING|808||0|");
        assertThat(keys(check(fi, edit(fi, "B_99.01,true", "B_99.01,yes")))).contains("BLOCKING|704||0|");
        assertThat(keys(check(fi, edit(fi, "B_99.01,true", "B_99.01,true\r\nB_99.01,true")))).contains("BLOCKING|703||0|");
        assertThat(keys(check(fi, edit(fi, "B_99.01,true", "B_99.02,true")))).contains("BLOCKING|510||0|", "BLOCKING|808||0|");
    }

    @Test
    void encoding() throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>(sample);
        files.put("reports/b_01.01.csv", new String(sample.get("reports/b_01.01.csv"), StandardCharsets.UTF_8)
                .replace("Banque Exemple SA", "Société Exemple").getBytes(StandardCharsets.ISO_8859_1));
        RoiValidator.Report r = RoiValidator.validate(RoiPackage.of(NAME, files, false), spec, TODAY);
        assertThat(keys(r)).contains("BLOCKING|306|B_01.01|0|");
    }

    @Test
    void csvStructure() throws IOException {
        String f = "reports/b_02.01.csv";
        assertThat(keys(check(f, edit(f, "c0050", "c0060")))).contains("BLOCKING|801|B_02.01|0|c0060");
        assertThat(keys(check(f, edit(f, "c0040,c0050", "c0040,c0040")))).contains("BLOCKING|802|B_02.01|0|c0040");
        assertThat(keys(check(f, edit(f, "C-2024-007,eba_CO:x2,,eba_CU:EUR,300000", "C-2024-007,eba_CO:x2,,eba_CU:EUR,300,000"))))
                .contains("BLOCKING|809|B_02.01|2|");
        assertThat(keys(check(f, edit(f, "C-2024-007,eba_CO:x2", "C-2023-001,eba_CO:x2")))).contains("BLOCKING|806|B_02.01|2|");
        assertThat(keys(check(f, edit(f, "C-2024-007,eba_CO:x2", ",eba_CO:x2")))).contains("BLOCKING|805|B_02.01|2|c0010");
    }

    @Test
    void valueFormats() throws IOException {
        String f = "reports/b_02.02.csv";
        assertThat(keys(check(f, edit(f, "2023-04-01", "01/04/2023")))).contains("BLOCKING|330|B_02.02|1|c0070");
        assertThat(keys(check(f, edit(f, "2023-04-01", "2023-02-30")))).contains("BLOCKING|330|B_02.02|1|c0070");
        assertThat(keys(check(f, edit(f, ",180,365,", ",6 mois,365,")))).contains("BLOCKING|331|B_02.02|1|c0100");
        assertThat(keys(check(f, edit(f, "eba_GA:FR,eba_GA:LU", "FR,eba_GA:LU")))).contains("BLOCKING|503|B_02.02|1|c0120");
        assertThat(keys(check("reports/b_02.01.csv", edit("reports/b_02.01.csv", "1200000", "1 200 000"))))
                .contains("BLOCKING|305|B_02.01|1|c0050");
        assertThat(keys(check("reports/b_02.03.csv", edit("reports/b_02.03.csv", "true", "yes")))).contains("BLOCKING|333|B_02.03|1|c0030");
        assertThat(keys(check("reports/b_01.01.csv", edit("reports/b_01.01.csv", "EXEMPLEBANQUESA00123", "EXEMPLEBANQUESA00124"))))
                .contains("WARNING|VR_LEI|B_01.01|1|c0010");
        assertThat(keys(check("reports/b_01.01.csv", edit("reports/b_01.01.csv", ",ACPR,", ",,")))).contains("WARNING|mandatory|B_01.01|1|c0050");
    }

    @Test
    void links() throws IOException {
        String f = "reports/b_02.02.csv";
        RoiValidator.Report r = check(f, edit(f, "IG-2022-001,EXEMPLEBANQUESA00123,EXEMPLESERVICES00357,eba_qCO:qx2000,F-PAI",
                "IG-2022-002,EXEMPLEBANQUESA00123,EXEMPLESERVICES00357,eba_qCO:qx2000,F-XYZ"));
        assertThat(keys(r)).contains("BLOCKING|807|B_02.02|4|c0010", "BLOCKING|807|B_02.02|4|c0050",
                "ADVICE|unused-contract|B_02.01|4|c0010");
    }

    @Test
    void businessRules() throws IOException {
        assertThat(keys(check("reports/b_02.02.csv", edit("reports/b_02.02.csv", "2023-04-01,2028-03-31", "2023-04-01,2023-03-31"))))
                .contains("WARNING|v8816|B_02.02|1|c0080", "WARNING|its-termination|B_02.02|1|c0090");
        assertThat(keys(check("reports/b_02.01.csv", edit("reports/b_02.01.csv", "eba_CO:x3,C-2024-007", "eba_CO:x3,"))))
                .contains("WARNING|v8805|B_02.01|3|c0030");
        assertThat(keys(check("reports/b_01.02.csv", edit("reports/b_01.02.csv", "eba_CU:EUR,48500000000", ","))))
                .contains("WARNING|v8804|B_01.02|1|c0110");
        assertThat(keys(check("reports/b_01.02.csv", edit("reports/b_01.02.csv", "eba_CU:EUR,48500000000", ",48500000000"))))
                .contains("WARNING|v8803|B_01.02|1|c0100");
        assertThat(keys(check("reports/b_02.01.csv", edit("reports/b_02.01.csv", "1200000", "-1200000"))))
                .contains("WARNING|v23716|B_02.01|1|c0050");
        assertThat(keys(check("reports/b_07.01.csv", edit("reports/b_07.01.csv", "eba_ZZ:x960,eba_ZZ:x964", "eba_ZZ:x959,"))))
                .contains("WARNING|v8825|B_07.01|1|c0060");
        assertThat(keys(check("reports/b_05.01.csv", edit("reports/b_05.01.csv", "EXEMPLECLOUDEU000479,eba_qCO:qx2000", "EXEMPLECLOUDEU000479,eba_qCO:qx2003"))))
                .contains("WARNING|v8817|B_05.01|1|c0020", "WARNING|its-codetype|B_02.02|1|c0040");
    }

    @Test
    void conditionalFieldsOfTheRegulation() throws IOException {
        String f = "reports/b_02.02.csv";
        assertThat(keys(check(f, edit(f, ",180,365,eba_GA:FR,", ",,365,eba_GA:FR,")))).contains("WARNING|its-cif|B_02.02|1|c0100");
        assertThat(keys(check(f, edit(f, "eba_BT:x28,eba_GA:FR,eba_GA:FR", "eba_BT:x28,,eba_GA:FR")))).contains("WARNING|its-storage|B_02.02|3|c0150");
        assertThat(keys(check("reports/b_05.02.csv", edit("reports/b_05.02.csv", ",2,EXEMPLECLOUDEU000479,eba_qCO:qx2000", ",2,,"))))
                .contains("WARNING|its-rank|B_05.02|2|c0060", "WARNING|its-rank|B_05.02|2|c0070");
        assertThat(keys(check("reports/b_04.01.csv", edit("reports/b_04.01.csv", "eba_ZZ:x838,BR-BE-01", "eba_ZZ:x838,"))))
                .contains("WARNING|its-branch|B_04.01|2|c0040");
    }

    @Test
    void consistencyAdvice() throws IOException {
        String f = "reports/b_07.01.csv";
        String noAssessment = new String(sample.get(f), StandardCharsets.UTF_8).lines()
                .filter(l -> !l.startsWith("IG-2022-001")).reduce((a, b) -> a + "\r\n" + b).orElseThrow() + "\r\n";
        RoiValidator.Report r = check(f, noAssessment);
        assertThat(keys(r)).contains("ADVICE|missing-assessment|B_02.02|4|");
        assertThat(r.count(Severity.BLOCKING)).isZero();
    }

    @Test
    void readsAFolderWithoutTopFolder() throws IOException, URISyntaxException {
        Path dir = Path.of(RoiValidatorTest.class.getResource("/sample/" + NAME).toURI());
        RoiValidator.Report r = RoiValidator.validate(RoiPackage.read(dir), spec, TODAY);
        assertThat(r.findings()).isEmpty();
    }

    @Test
    void csvReader() {
        Csv.Result r = Csv.parse("a,\"b,c\",\"d \"\"e\"\"\"\r\nf,,g\n");
        assertThat(r.rows()).containsExactly(List.of("a", "b,c", "d \"e\""), List.of("f", "", "g"));
        assertThat(Csv.parse("a,\"b\n").unterminatedQuote()).isTrue();
    }
}
