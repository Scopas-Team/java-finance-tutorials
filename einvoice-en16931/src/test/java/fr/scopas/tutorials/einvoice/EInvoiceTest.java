package fr.scopas.tutorials.einvoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.xml.sax.SAXException;

class EInvoiceTest {

    private static String resource(String name) throws IOException {
        try (InputStream in = EInvoiceTest.class.getResourceAsStream("/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static EInvoice.Report read(String xml) throws Exception {
        return EInvoice.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    @ParameterizedTest
    @CsvSource({"invoice-cii.xml, CII, 1380.00", "invoice-ubl.xml, UBL, 1000.00"})
    void readsBothSyntaxesIntoTheSameModel(String file, String syntax, BigDecimal payable) throws Exception {
        EInvoice.Report report = read(resource(file));
        assertThat(report.errors()).isEmpty();
        assertThat(report.isValid()).isTrue();
        assertThat(report.invoice().syntax()).isEqualTo(syntax);
        assertThat(report.invoice().lines()).hasSize(2);
        assertThat(report.invoice().buyer().siren()).isEqualTo("111111118");
        assertThat(report.invoice().totals().gross()).isEqualByComparingTo("1380");
        assertThat(report.invoice().totals().payable()).isEqualByComparingTo(payable);
    }

    @Test
    void reportsEveryErrorOfTheFaultyInvoice() throws Exception {
        assertThat(read(resource("invoice-errors.xml")).errors()).containsExactly(
                "BR-03: missing issue date",
                "BR-CO-10: sum of the lines is 1201.00 but should be 1211.00",
                "BR-CO-15: total with VAT is 1390.00 but should be 1265.00",
                "BR-CO-16: amount due is 1000.00 but should be 1010.00",
                "BR-CO-17: VAT S 20% is 115.00 but base x rate gives 230.00",
                "Invalid buyer SIREN: 111111119");
    }

    /** 230.99 is less than 1.00 away from the expected 230.00; 231.00 isn't. */
    @ParameterizedTest
    @CsvSource({"230.99, false", "231.00, true"})
    void allowsAVatDifferenceOfLessThanOneUnit(String vat, boolean refused) throws Exception {
        String xml = resource("invoice-cii.xml").replace(
                "<ram:CalculatedAmount>230.00", "<ram:CalculatedAmount>" + vat);
        assertThat(read(xml).errors().stream().anyMatch(e -> e.startsWith("BR-CO-17"))).isEqualTo(refused);
    }

    @ParameterizedTest
    @CsvSource({"0.125, 0.13", "-0.125, -0.12", "-0.005, 0.00", "1.004, 1.00"})
    void roundsHalvesUpLikeXPath(BigDecimal value, BigDecimal expected) {
        assertThat(EInvoice.cents(value)).isEqualTo(expected);
    }

    @Test
    void checksTheSirenDigit() {
        assertThat(EInvoice.isSiren("123456782")).isTrue();
        assertThat(EInvoice.isSiren("123456789")).isFalse();
        assertThat(EInvoice.isSiren("12345678")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1 380.00", "1E3", "NaN"})
    void refusesAmountsThatAreNotXmlDecimals(String amount) throws Exception {
        String xml = resource("invoice-cii.xml").replace(
                "<ram:GrandTotalAmount>1380.00", "<ram:GrandTotalAmount>" + amount);
        assertThatThrownBy(() -> read(xml)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesOtherXmlFiles() {
        assertThatThrownBy(() -> read("<Invoice/>")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesExternalEntities() {
        String xxe = """
                <?xml version="1.0"?>
                <!DOCTYPE d [<!ENTITY x SYSTEM "file:///etc/passwd">]>
                <Invoice>&x;</Invoice>
                """;
        assertThatThrownBy(() -> read(xxe)).isInstanceOf(SAXException.class);
    }
}
