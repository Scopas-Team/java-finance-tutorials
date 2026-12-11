package fr.scopas.tutorials.einvoice;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The sample PDFs are fictional and were written without a PDF library: a Factur-X EN 16931 invoice, the same
 * with its attachment declared in a compressed object stream (cross-reference stream), a PDF with several
 * problems, and a plain PDF without an attachment. The same files are on scopas.fr for the online tool.
 */
class FacturXTest {

    private static byte[] pdf(String name) throws IOException {
        try (InputStream in = FacturXTest.class.getResourceAsStream("/" + name)) {
            return in.readAllBytes();
        }
    }

    private static List<String> keys(FacturX.Report r) {
        return r.findings().stream().map(FacturX.Finding::key).toList();
    }

    @Test
    void readsTheEmbeddedInvoiceAndItsMetadata() throws Exception {
        FacturX.Report r = FacturX.read(pdf("facturx-exemple.pdf"));
        assertThat(r.findings()).isEmpty();
        assertThat(r.name()).isEqualTo("factur-x.xml");
        assertThat(r.profile()).isEqualTo("EN 16931");
        assertThat(r.level()).isEqualTo("EN 16931");
        assertThat(r.pdfaPart()).isEqualTo("3");
        assertThat(r.pdfaConformance()).isEqualTo("B");
        assertThat(r.relationship()).isEqualTo("Data");
        // the XML found is the invoice: check it with EInvoice
        EInvoice.Report invoice = EInvoice.read(new ByteArrayInputStream(r.xml()));
        assertThat(invoice.isValid()).isTrue();
        assertThat(invoice.invoice().totals().payable()).isEqualByComparingTo("1380");
    }

    @Test
    void findsAnAttachmentDeclaredInAnObjectStream() throws Exception {
        FacturX.Report r = FacturX.read(pdf("facturx-objstm.pdf"));
        assertThat(r.findings()).isEmpty();
        assertThat(r.name()).isEqualTo("factur-x.xml");
        assertThat(new String(r.xml(), StandardCharsets.UTF_8)).contains("FACT-2026-0412");
    }

    @Test
    void reportsPdfProblems() throws Exception {
        FacturX.Report r = FacturX.read(pdf("facturx-erreurs.pdf"));
        assertThat(keys(r)).containsExactly("WARNING|name", "WARNING|no-relationship", "WARNING|not-pdfa3",
                "WARNING|profile-mismatch");
        assertThat(r.findings().get(3).args()).containsEntry("v", "BASIC").containsEntry("w", "EN 16931");
        assertThat(EInvoice.read(new ByteArrayInputStream(r.xml())).isValid()).isFalse();
    }

    @Test
    void aPlainPdfIsNotAnElectronicInvoice() throws Exception {
        FacturX.Report r = FacturX.read(pdf("pdf-simple.pdf"));
        assertThat(keys(r)).containsExactly("ERROR|no-attachment", "WARNING|no-fx");
        assertThat(r.hasErrors()).isTrue();
        assertThat(r.xml()).isNull();
    }

    @Test
    void refusesEncryptedOrNonPdfFiles() throws Exception {
        assertThat(keys(FacturX.read("<xml/>".getBytes(StandardCharsets.UTF_8)))).containsExactly("ERROR|not-pdf");
        assertThat(keys(FacturX.read(encrypted()))).containsExactly("ERROR|encrypted");
    }

    @Test
    void mapsSpecificationIdentifiersToProfiles() {
        assertThat(FacturX.levelOf("urn:factur-x.eu:1p0:minimum")).isEqualTo("MINIMUM");
        assertThat(FacturX.levelOf("urn:cen.eu:en16931:2017#compliant#urn:factur-x.eu:1p0:basic")).isEqualTo("BASIC");
        assertThat(FacturX.levelOf("urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0")).isEqualTo("XRECHNUNG");
        assertThat(FacturX.levelOf("urn:example")).isNull();
        assertThat(FacturX.normLevel("en16931")).isEqualTo("EN 16931");
        assertThat(FacturX.pdfString("<FEFF0066002D0078>")).isEqualTo("f-x");
        assertThat(FacturX.pdfString("(a\\(b\\)\\101)")).isEqualTo("a(b)A");
    }

    private static byte[] encrypted() throws IOException {
        String s = new String(pdf("facturx-exemple.pdf"), StandardCharsets.ISO_8859_1);
        return s.replace("trailer\n<</Size", "trailer\n<</Encrypt 99 0 R/Size").getBytes(StandardCharsets.ISO_8859_1);
    }

    /** Writes the cases and the findings to build/facturx-crosscheck for scopas-website/scripts/facturx-crosscheck.js. */
    @Test
    void exportForCrossCheck() throws IOException {
        Map<String, byte[]> cases = new LinkedHashMap<>();
        for (String f : List.of("facturx-exemple.pdf", "facturx-objstm.pdf", "facturx-erreurs.pdf", "pdf-simple.pdf")) {
            cases.put(f, pdf(f));
        }
        cases.put("encrypted.pdf", encrypted());
        cases.put("not-a-pdf.pdf", "<xml/>".getBytes(StandardCharsets.UTF_8));
        Path out = Path.of("build", "facturx-crosscheck");
        Files.createDirectories(out);
        for (Map.Entry<String, byte[]> e : cases.entrySet()) {
            FacturX.Report r = FacturX.read(e.getValue());
            Files.write(out.resolve(e.getKey()), e.getValue());
            Files.write(out.resolve(e.getKey() + ".txt"), List.of(String.join(" ", keys(r)),
                    String.valueOf(r.name()), String.valueOf(r.profile()), String.valueOf(r.level()),
                    String.valueOf(r.xml() == null ? 0 : r.xml().length)));
        }
    }
}
