package fr.scopas.tutorials.iban;

import static org.assertj.core.api.Assertions.assertThat;

import fr.scopas.tutorials.iban.Iban.Result;
import org.junit.jupiter.api.Test;

class IbanTest {

    @Test
    void validIbans() {
        assertThat(Iban.check("FR76 3000 6000 0112 3456 7890 189")).isEqualTo(Result.VALID);
        assertThat(Iban.check("GB82 WEST 1234 5698 7654 32")).isEqualTo(Result.VALID);
        assertThat(Iban.check("de89 3704 0044 0532 0130 00")).isEqualTo(Result.VALID);
    }

    @Test
    void typoIsCaught() {
        // Two digits swapped: the mod-97 check catches every single swap of adjacent characters
        assertThat(Iban.check("FR76 3000 6000 0112 3456 7890 198")).isEqualTo(Result.BAD_CHECK_DIGITS);
        assertThat(Iban.check("FR76 3000 6000 0112 3456 7890 18")).isEqualTo(Result.BAD_LENGTH);
        assertThat(Iban.check("XX76 3000")).isEqualTo(Result.UNKNOWN_COUNTRY);
        assertThat(Iban.check("FR7A 3000")).isEqualTo(Result.BAD_FORMAT);
    }

    @Test
    void computeCheckDigits() {
        assertThat(Iban.checkDigits("FR", "30006000011234567890189")).isEqualTo("76");
        assertThat(Iban.checkDigits("GB", "WEST12345698765432")).isEqualTo("82");
    }
}
