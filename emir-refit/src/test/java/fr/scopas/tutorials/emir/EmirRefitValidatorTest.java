package fr.scopas.tutorials.emir;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.Test;

import fr.scopas.tutorials.emir.EmirRefitValidator.Issue;
import fr.scopas.tutorials.emir.EmirRefitValidator.Result;

class EmirRefitValidatorTest {

    static final EmirRefitValidator V = EmirRefitValidator.withBundledRules();

    static String sample(String name) throws IOException {
        try (InputStream in = EmirRefitValidatorTest.class.getResourceAsStream(name)) {
            return new String(Objects.requireNonNull(in).readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static List<String> codes(Result r, int report) {
        return r.issues().stream().filter(i -> i.report() == report).map(Issue::code).toList();
    }

    @Test
    void cleanSampleHasNoFinding() throws IOException {
        Result r = V.validate(sample("emir-refit-exemple.xml"));
        assertThat(r.kind()).isEqualTo("auth.030");
        assertThat(r.records()).isEqualTo(7);
        assertThat(r.reports()).extracting(EmirRefitValidator.Report::action)
                .containsExactly("NEWT", "NEWT", "NEWT", "VALU", "MODI", "TERM", "EROR");
        assertThat(r.issues()).isEmpty();
    }

    @Test
    void errorSampleGivesTheExpectedRules() throws IOException {
        Result r = V.validate(sample("emir-refit-erreurs.xml"));
        // interest rate swap: lower-case UTI, expiry before effective date, special currency, floating leg without spread
        assertThat(codes(r, 1)).contains("EMIR-XML-002", "EMIR-VR-2001-02", "EMIR-VR-2044-02", "EMIR-VR-2022-01", "EMIR-VR-2109-01");
        // FX forward: wrong LEI check digits, settlement currency on a physical trade, both FX rates
        assertThat(codes(r, 2)).containsExactlyInAnyOrder("EMIR-VR-1009-01", "EMIR-VR-2019-05", "EMIR-VR-2113-02");
        // option: wrong ISIN, elements out of order, no premium, confirmed before execution
        assertThat(codes(r, 3)).contains("EMIR-XML-002", "EMIR-VR-2014-01", "EMIR-VR-2028-02", "EMIR-VR-2139-01", "EMIR-VR-2140-01");
        // valuation update without its timestamp: mandatory for VALU
        assertThat(codes(r, 4)).containsExactly("EMIR-M");
        assertThat(codes(r, 0)).containsExactly("NB-RCRDS");
    }

    @Test
    void notXmlAndOtherMessages() {
        assertThat(V.validate("<Document><DerivsTradRpt>").issues()).extracting(Issue::code).containsExactly("EMIR-XML-001");
        assertThat(V.validate("plain text").kind()).isEqualTo("invalid");
        assertThat(V.validate("<Document><DerivsTradMrgnDataRpt/></Document>").kind()).isEqualTo("margins");
    }

    @Test
    void identifiers() {
        assertThat(EmirRefitValidator.isLei("969500SCOPASDEMO0180")).isTrue();
        assertThat(EmirRefitValidator.isLei("969500SCOPASDEMO0181")).isFalse();
        assertThat(EmirRefitValidator.isLei("969500WP61NBK098AC47")).isTrue();
        assertThat(EmirRefitValidator.isIsin("FR0000120271")).isTrue();
        assertThat(EmirRefitValidator.isIsin("US0378331005")).isTrue();
        assertThat(EmirRefitValidator.isIsin("US0378331006")).isFalse();
    }

    @Test
    void exactDecimals() {
        assertThat(EmirRefitValidator.cmpDec("1.0000000000000000001", "1")).isEqualTo(1);
        assertThat(EmirRefitValidator.cmpDec("-0.0", "0")).isZero();
        assertThat(EmirRefitValidator.cmpDec("-1", "-0.5")).isEqualTo(-1);
        assertThat(EmirRefitValidator.cmpDec("010.50", "10.5")).isZero();
    }
}
