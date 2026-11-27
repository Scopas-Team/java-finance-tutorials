package fr.scopas.tutorials.iso20022;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.xml.sax.SAXException;

class Pain001Test {

    private static InputStream resource(String name) {
        return Pain001Test.class.getResourceAsStream("/" + name);
    }

    @Test
    void readsAValidFile() throws Exception {
        Pain001.Report report = Pain001.read(resource("pain001-valid.xml"));
        assertThat(report.isValid()).isTrue();
        assertThat(report.messageId()).isEqualTo("SCOPAS-2026-11-27-001");
        assertThat(report.transfers()).hasSize(2);
        assertThat(report.transfers().getFirst().iban()).isEqualTo("DE89370400440532013000");
        assertThat(report.transfers().getFirst().currency()).isEqualTo("EUR");
    }

    @Test
    void catchesWrongTotals() throws Exception {
        Pain001.Report report = Pain001.read(resource("pain001-wrong-totals.xml"));
        assertThat(report.isValid()).isFalse();
        assertThat(report.errors()).anySatisfy(e -> assertThat(e).contains("CtrlSum is 1500.00"));
        assertThat(report.errors()).anySatisfy(e -> assertThat(e).contains("NbOfTxs is 3"));
    }

    @Test
    void refusesExternalEntities() {
        String xxe = """
                <?xml version="1.0"?>
                <!DOCTYPE d [<!ENTITY x SYSTEM "file:///etc/passwd">]>
                <Document><CstmrCdtTrfInitn><GrpHdr><MsgId>&x;</MsgId></GrpHdr></CstmrCdtTrfInitn></Document>
                """;
        assertThatThrownBy(() -> Pain001.read(new ByteArrayInputStream(xxe.getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(SAXException.class);
    }
}
