package fr.scopas.tutorials.securities;

import static org.assertj.core.api.Assertions.assertThat;

import fr.scopas.tutorials.securities.SecurityId.Type;
import org.junit.jupiter.api.Test;

class SecurityIdTest {

    @Test
    void realIsins() {
        assertThat(SecurityId.isValid("US0378331005")).as("Apple").isTrue();
        assertThat(SecurityId.isValid("FR0000120271")).as("TotalEnergies").isTrue();
        assertThat(SecurityId.isValid("GB0002634946")).as("BAE Systems").isTrue();
        assertThat(SecurityId.isinCheckDigit("US037833100")).isEqualTo('5');
    }

    @Test
    void realCusipsAndSedols() {
        assertThat(SecurityId.type("037833100")).isEqualTo(Type.CUSIP);
        assertThat(SecurityId.isValid("037833100")).as("Apple CUSIP").isTrue();
        assertThat(SecurityId.type("B0YBKJ7")).isEqualTo(Type.SEDOL);
        assertThat(SecurityId.isValid("B0YBKJ7")).isTrue();
        assertThat(SecurityId.isValid("0263494")).as("BAE Systems SEDOL").isTrue();
    }

    @Test
    void typosAreCaught() {
        assertThat(SecurityId.isValid("FR0000120272")).isFalse();
        assertThat(SecurityId.isValid("037833101")).isFalse();
        assertThat(SecurityId.isValid("B0YBKJ8")).isFalse();
        assertThat(SecurityId.type("HELLO")).isEqualTo(Type.UNKNOWN);
    }

    @Test
    void conversions() {
        assertThat(SecurityId.cusipToIsin("037833100", "US")).isEqualTo("US0378331005");
        assertThat(SecurityId.sedolToIsin("0263494")).isEqualTo("GB0002634946");
        assertThat(SecurityId.sedolToIsin("B0YBKJ7")).isEqualTo("GB00B0YBKJ77");
    }
}
