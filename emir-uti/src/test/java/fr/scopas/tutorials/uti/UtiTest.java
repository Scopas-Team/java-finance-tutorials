package fr.scopas.tutorials.uti;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import fr.scopas.tutorials.uti.Uti.Status;
import fr.scopas.tutorials.uti.UtiWaterfall.Generator;
import fr.scopas.tutorials.uti.UtiWaterfall.ThirdCountry;
import fr.scopas.tutorials.uti.UtiWaterfall.Trade;
import fr.scopas.tutorials.uti.UtiWaterfall.Type;

class UtiTest {

    static final String SEB = "969500WP61NBK098AC47";
    static final String BNP = "R0MUWSFPU8MPRO8K5P83";

    @Test
    void wellFormedNewTradeUti() {
        var r = Uti.check(SEB + "TRADE000123", true);
        assertThat(r.status()).isEqualTo(Status.OK);
        assertThat(r.findings()).isEmpty();
        assertThat(Uti.check("  " + SEB + "X  ", true).uti()).as("outer spaces removed").isEqualTo(SEB + "X");
    }

    @Test
    void lowerCaseIsRejectedForNewTradesOnly() {
        assertThat(Uti.check(SEB + "trade1", true).findings()).containsExactly(Uti.NEW_TRADE_CHARACTERS);
        assertThat(Uti.check(SEB + "trade1", false).status()).isEqualTo(Status.OK);
    }

    @Test
    void separatorsAreToleratedForLaterReportsButNotAtTheEdges() {
        assertThat(Uti.check("LEGACY.UTI-2019_01:A", false).status()).isEqualTo(Status.OK);
        assertThat(Uti.check("LEGACY.UTI-2019_01:A", true).findings()).containsExactly(Uti.NEW_TRADE_CHARACTERS, Uti.LEI_PREFIX);
        assertThat(Uti.check("-LEGACY", false).findings()).containsExactly(Uti.EDGE);
        assertThat(Uti.check("LEGACY_", false).findings()).containsExactly(Uti.EDGE);
    }

    @Test
    void lengthAndCharacters() {
        assertThat(Uti.check(SEB + "A".repeat(32), true).status()).as("52 characters").isEqualTo(Status.OK);
        assertThat(Uti.check(SEB + "A".repeat(33), true).findings()).containsExactly(Uti.LENGTH);
        assertThat(Uti.check(SEB + " 123", false).findings()).as("space inside").containsExactly(Uti.CHARACTERS);
        assertThat(Uti.check(SEB + "/123", true).findings()).containsExactly(Uti.CHARACTERS, Uti.NEW_TRADE_CHARACTERS);
        assertThat(Uti.check("", true).findings()).containsExactly(Uti.EMPTY);
    }

    @Test
    void lePrefixIsAWarning() {
        var r = Uti.check("969500WP61NBK098AC48TRADE1", true);
        assertThat(r.status()).isEqualTo(Status.WARNING);
        assertThat(r.findings()).containsExactly(Uti.LEI_PREFIX);
        assertThat(Uti.check(SEB, true).findings()).as("nothing after the LEI").containsExactly(Uti.NO_CODE);
        assertThat(Uti.check("ABC123", true).findings()).containsExactly(Uti.LEI_PREFIX);
    }

    @Test
    void duplicatesInAList() {
        var results = Uti.checkAll(List.of(SEB + "A1", "", SEB + "A1", SEB + "A2"), true);
        assertThat(results).hasSize(3);
        assertThat(results.get(1).findings()).containsExactly(Uti.DUPLICATE);
        assertThat(results.get(1).status()).isEqualTo(Status.WARNING);
    }

    @Test
    void generate() {
        assertThat(Uti.generate(SEB, "trade-000123")).isEqualTo(SEB + "TRADE000123");
        assertThat(Uti.generate(" 969500wp61nbk098ac47 ", "x")).isEqualTo(SEB + "X");
        assertThatThrownBy(() -> Uti.generate("969500WP61NBK098AC48", "X")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Uti.generate(SEB, "---")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Uti.generate(SEB, "A".repeat(33))).isInstanceOf(IllegalArgumentException.class);
        assertThat(Uti.check(Uti.generate(SEB, "A".repeat(32)), true).status()).isEqualTo(Status.OK);
    }

    @Test
    void reversedLeiTieBreak() {
        // SEB reversed starts with 7, BNP reversed with 3: digits sort in order, so BNP comes first
        assertThat(Uti.firstByReversedLei(SEB, BNP)).isEqualTo(BNP);
        assertThat(Uti.firstByReversedLei(BNP, SEB)).isEqualTo(BNP);
        // digits come before letters
        assertThat(Uti.firstByReversedLei("AAAAAAAAAAAAAAAAAA1Z", "AAAAAAAAAAAAAAAAAAZ1")).isEqualTo("AAAAAAAAAAAAAAAAAAZ1");
    }

    static Trade trade(boolean cleared, boolean onVenue, ThirdCountry tc, boolean confirmed, Type a, Type b, boolean agreed) {
        return new Trade(cleared, false, onVenue, tc, confirmed, false, agreed, a, b, SEB, BNP);
    }

    @Test
    void waterfall() {
        assertThat(UtiWaterfall.whoGenerates(trade(true, true, ThirdCountry.NONE, true, Type.FC, Type.FC, true)).who()).isEqualTo(Generator.CCP);
        assertThat(UtiWaterfall.whoGenerates(trade(false, true, ThirdCountry.NONE, true, Type.FC, Type.FC, true)).who()).isEqualTo(Generator.VENUE);
        assertThat(UtiWaterfall.whoGenerates(trade(false, false, ThirdCountry.THIRD_COUNTRY_FIRST, false, Type.FC, Type.FC, false)).who()).isEqualTo(Generator.THIRD_COUNTRY_RULES);
        assertThat(UtiWaterfall.whoGenerates(trade(false, false, ThirdCountry.EU_FIRST, false, Type.FC, Type.FC, false)))
                .isEqualTo(new UtiWaterfall.Decision(Generator.COUNTERPARTY_B, "7(3)(c)(ii)"));
        assertThat(UtiWaterfall.whoGenerates(trade(false, false, ThirdCountry.NONE, true, Type.FC, Type.NFC_MINUS, false)).who()).isEqualTo(Generator.CONFIRMATION_PLATFORM);
        assertThat(UtiWaterfall.whoGenerates(trade(false, false, ThirdCountry.NONE, false, Type.NFC_MINUS, Type.FC, false)))
                .isEqualTo(new UtiWaterfall.Decision(Generator.COUNTERPARTY_B, "7(3)(e)(i)"));
        assertThat(UtiWaterfall.whoGenerates(trade(false, false, ThirdCountry.NONE, false, Type.NFC_PLUS, Type.NFC_MINUS, false)))
                .isEqualTo(new UtiWaterfall.Decision(Generator.COUNTERPARTY_A, "7(3)(e)(ii)"));
        assertThat(UtiWaterfall.whoGenerates(trade(false, false, ThirdCountry.NONE, false, Type.FC, Type.FC, true)).who()).isEqualTo(Generator.AS_AGREED);
        assertThat(UtiWaterfall.whoGenerates(trade(false, false, ThirdCountry.NONE, false, Type.FC, Type.FC, false)).who()).isEqualTo(Generator.COUNTERPARTY_B);
        var noLeis = new Trade(false, false, false, ThirdCountry.NONE, false, false, false, Type.FC, Type.FC, "", BNP);
        assertThat(UtiWaterfall.whoGenerates(noLeis).who()).isEqualTo(Generator.NEEDS_LEIS);
        var ccps = new Trade(true, true, false, ThirdCountry.NONE, false, false, false, Type.FC, Type.FC, SEB, BNP);
        assertThat(UtiWaterfall.whoGenerates(ccps).rule()).as("between two CCPs: the later cases apply").isEqualTo("7(3)(e)(iii)");
        var same = new Trade(false, false, false, ThirdCountry.SAME_DEADLINE, false, true, false, Type.FC, Type.FC, SEB, BNP);
        assertThat(UtiWaterfall.whoGenerates(same).who()).isEqualTo(Generator.TRADE_REPOSITORY);
    }
}
