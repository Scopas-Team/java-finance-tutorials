package fr.scopas.tutorials.lei;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class LeiTest {

    @Test
    void realLeisAreValid() {
        assertThat(Lei.isValid("969500WP61NBK098AC47")).isTrue(); // SEB SA
        assertThat(Lei.isValid("R0MUWSFPU8MPRO8K5P83")).isTrue(); // BNP Paribas
        assertThat(Lei.isValid("9695 00WP 61NB K098 AC47")).as("spaces are ignored").isTrue();
    }

    @Test
    void typosAreCaught() {
        assertThat(Lei.isValid("969500WP61NBK098AC48")).as("wrong check digits").isFalse();
        assertThat(Lei.isValid("969500WP61NBK089AC47")).as("two characters swapped").isFalse();
        assertThat(Lei.isValid("969500WP61NBK098AC4")).as("too short").isFalse();
        assertThat(Lei.isValid("969500WP61NBK098ACX7")).as("letter in the check digits").isFalse();
    }

    @Test
    void computeCheckDigits() {
        assertThat(Lei.checkDigits("969500WP61NBK098AC")).isEqualTo("47");
        assertThat(Lei.checkDigits("R0MUWSFPU8MPRO8K5P")).isEqualTo("83");
        assertThatThrownBy(() -> Lei.checkDigits("SHORT")).isInstanceOf(IllegalArgumentException.class);
    }
}
