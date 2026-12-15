package fr.scopas.tutorials.uti;

/**
 * Who generates the UTI of a derivative under EMIR Refit: Article 7(3) of Implementing Regulation (EU) 2022/1860,
 * checked in that order, the first case that applies wins. Article 7(5) also lets the responsible entity delegate the
 * generation, and Article 7(4) asks for the UTI to reach the other counterparty by 10:00 UTC on the next working day.
 *
 * Same logic as the "Who generates the UTI?" part of https://scopas.fr/en/tools/emir-uti-checker/.
 */
public final class UtiWaterfall {

    /** EMIR status of a counterparty. OTHER: none of these (for example an entity outside the scope). */
    public enum Type { FC, NFC_PLUS, NFC_MINUS, OTHER }

    /** Whether a counterparty also reports under third-country rules, and whose deadline comes first. */
    public enum ThirdCountry { NONE, THIRD_COUNTRY_FIRST, EU_FIRST, SAME_DEADLINE }

    /** The entity that generates the UTI. NEEDS_LEIS: the LEI tie-break applies, but the two LEIs are missing or invalid. */
    public enum Generator {
        CCP, VENUE, THIRD_COUNTRY_RULES, CONFIRMATION_PLATFORM, TRADE_REPOSITORY, AS_AGREED, COUNTERPARTY_A, COUNTERPARTY_B, NEEDS_LEIS
    }

    /** The facts of the trade. "agreed": the counterparties have agreed who generates the UTI. */
    public record Trade(boolean cleared, boolean betweenTwoCcps, boolean onVenue, ThirdCountry thirdCountry,
                        boolean electronicConfirmation, boolean singleTradeRepository, boolean agreed,
                        Type typeA, Type typeB, String leiA, String leiB) {
    }

    /** The answer and the paragraph of Article 7(3) it comes from. */
    public record Decision(Generator who, String rule) {
    }

    private UtiWaterfall() {
    }

    public static Decision whoGenerates(Trade t) {
        if (t.cleared() && !t.betweenTwoCcps()) {
            return new Decision(Generator.CCP, "7(3)(a)");
        }
        if (t.onVenue() && !t.cleared()) {
            return new Decision(Generator.VENUE, "7(3)(b)");
        }
        switch (t.thirdCountry()) {
            case THIRD_COUNTRY_FIRST -> {
                return new Decision(Generator.THIRD_COUNTRY_RULES, "7(3)(c)");
            }
            case EU_FIRST -> {
                if (t.electronicConfirmation()) {
                    return new Decision(Generator.CONFIRMATION_PLATFORM, "7(3)(c)(i)");
                }
                return t.agreed() ? new Decision(Generator.AS_AGREED, "7(3)(c)(ii)") : tieBreak(t, "7(3)(c)(ii)");
            }
            case SAME_DEADLINE -> {
                if (t.agreed()) {
                    return new Decision(Generator.AS_AGREED, "7(3)(c)");
                }
                if (t.electronicConfirmation()) {
                    return new Decision(Generator.CONFIRMATION_PLATFORM, "7(3)(c)");
                }
                if (t.singleTradeRepository()) {
                    return new Decision(Generator.TRADE_REPOSITORY, "7(3)(c)");
                }
                return tieBreak(t, "7(3)(c)");
            }
            case NONE -> {
                // the next cases apply
            }
        }
        if (t.electronicConfirmation()) {
            return new Decision(Generator.CONFIRMATION_PLATFORM, "7(3)(d)");
        }
        if (t.typeA() == Type.FC && isNfc(t.typeB())) {
            return new Decision(Generator.COUNTERPARTY_A, "7(3)(e)(i)");
        }
        if (t.typeB() == Type.FC && isNfc(t.typeA())) {
            return new Decision(Generator.COUNTERPARTY_B, "7(3)(e)(i)");
        }
        if (t.typeA() == Type.NFC_PLUS && t.typeB() == Type.NFC_MINUS) {
            return new Decision(Generator.COUNTERPARTY_A, "7(3)(e)(ii)");
        }
        if (t.typeB() == Type.NFC_PLUS && t.typeA() == Type.NFC_MINUS) {
            return new Decision(Generator.COUNTERPARTY_B, "7(3)(e)(ii)");
        }
        return t.agreed() ? new Decision(Generator.AS_AGREED, "7(3)(e)(iii)") : tieBreak(t, "7(3)(e)(iii)");
    }

    private static boolean isNfc(Type type) {
        return type == Type.NFC_PLUS || type == Type.NFC_MINUS;
    }

    private static Decision tieBreak(Trade t, String rule) {
        String a = t.leiA() == null ? "" : t.leiA().strip().toUpperCase(java.util.Locale.ROOT);
        String b = t.leiB() == null ? "" : t.leiB().strip().toUpperCase(java.util.Locale.ROOT);
        if (!Uti.isValidLei(a) || !Uti.isValidLei(b) || a.equals(b)) {
            return new Decision(Generator.NEEDS_LEIS, rule);
        }
        return new Decision(Uti.firstByReversedLei(a, b).equals(a) ? Generator.COUNTERPARTY_A : Generator.COUNTERPARTY_B, rule);
    }
}
