package fr.scopas.tutorials.fix;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import fr.scopas.tutorials.fix.FixMessage.Issue;

class FixLogTest {

    static final String LOGON = "8=FIX.4.2|9=65|35=A|49=SERVER|56=CLIENT|34=177|52=20090107-18:15:16|98=0|108=30|10=062|";

    static List<String> codes(FixMessage m) {
        return m.issues().stream().map(Issue::code).toList();
    }

    @Test
    void bodyLengthAndCheckSumOfAWellKnownLogon() {
        FixMessage m = FixLog.parse(LOGON).getFirst();
        assertThat(FixLog.lengths(m.fields())).isEqualTo(new FixLog.Lengths(65, "062"));
        assertThat(FixLog.analyse(LOGON.replace("|", "\u0001")).messages().getFirst().issues()).isEmpty();
    }

    @Test
    void anyDelimiterAndLogPrefixesAreRead() {
        FixLog log = FixLog.analyse("09:00:00.123 IN " + LOGON.replace("|", "^A") + "\n<- " + LOGON.replace("|", "<SOH>"));
        assertThat(log.messages()).hasSize(2);
        assertThat(log.messages().get(0).prefix()).isEqualTo("09:00:00.123 IN");
        assertThat(log.messages().get(1).delim()).isEqualTo(FixLog.SOH);
        assertThat(codes(log.messages().get(1))).as("the same Logon twice: sequence too low").containsExactly("seq-low");
    }

    @Test
    void wrongCheckSumAndBodyLength() {
        assertThat(codes(FixLog.analyse(LOGON.replace("10=062", "10=063")).messages().getFirst())).containsExactly("checksum");
        assertThat(codes(FixLog.analyse(LOGON.replace("9=65", "9=64")).messages().getFirst())).as("the edit changes the CheckSum too").containsExactly("bodylength", "checksum");
    }

    @Test
    void theSampleSessionHidesFiveProblems() throws Exception {
        FixLog log = FixLog.analyse(Logs.sample());
        assertThat(log.messages()).hasSize(10);
        assertThat(codes(log.messages().get(0))).containsExactly("password");
        assertThat(codes(log.messages().get(6))).containsExactlyInAnyOrder("qty-sum", "seq-gap");
        assertThat(codes(log.messages().get(7))).containsExactly("missing");
        assertThat(log.messages().get(8).ref()).as("the reject points at the order without a price").isEqualTo(8);
        assertThat(codes(log.messages().get(9))).containsExactly("checksum");
        Order first = log.orders().getFirst();
        assertThat(first.events()).containsExactly(3, 4, 5, 6, 7, 10);
        assertThat(first.status()).isEqualTo("2");
        assertThat(first.ack()).isEqualTo(2.0);
        assertThat(log.orders().get(1).rejectedBy()).isEqualTo(9);
    }

    @Test
    void versions() throws Exception {
        FixLog log = FixLog.analyse(Logs.all().get("fixt"));
        assertThat(log.messages().get(1).version().label()).as("from the Logon's DefaultApplVerID").isEqualTo("FIX 5.0 SP2");
        assertThat(codes(log.messages().get(2))).as("ExecType 2 is gone since FIX 4.3").contains("exectype-old");
        assertThat(codes(log.messages().get(3))).as("no Logon for this sender").contains("no-applverid");
        assertThat(codes(log.messages().get(4))).contains("applverid");
    }

    @Test
    void groupsAndRawData() throws Exception {
        FixLog groups = FixLog.analyse(Logs.all().get("groups"));
        assertThat(codes(groups.messages().get(0))).containsExactly("group");
        assertThat(codes(groups.messages().get(1))).containsExactly("duplicate");
        FixLog raw = FixLog.analyse(Logs.all().get("rawdata"));
        assertThat(raw.messages().getFirst().get(96)).as("the delimiter inside RawData is data").isEqualTo("ab|cd");
        assertThat(codes(raw.messages().getFirst())).containsExactly("password");
    }

    @Test
    void executions() throws Exception {
        FixLog log = FixLog.analyse(Logs.all().get("executions"));
        assertThat(codes(log.messages().get(2))).as("AvgPx 400.15 for a VWAP of 400.1455").containsExactlyInAnyOrder("overfill", "filled-leaves", "avgpx");
        assertThat(codes(log.messages().get(5))).containsExactlyInAnyOrder("qty-sum", "filled-leaves", "avgpx");
        assertThat(log.orders().get(0).ack()).isEqualTo(1.25);
        assertThat(log.orders().get(1).cxlReject()).isEqualTo("0");
    }

    @Test
    void quickFixDictionaryIsRead() throws Exception {
        FixDict d = FixDict.parse(Logs.dictionaryXml());
        assertThat(d.begin()).isEqualTo("FIX.4.4");
        assertThat(d.label()).isEqualTo("FIX 4.4");
        assertThat(d.fieldCount()).isEqualTo(51);
        assertThat(d.messages()).containsKeys("0", "A", "3", "D", "G", "8", "U1");
        assertThat(d.messages().get("U1").name()).isEqualTo("BrokerAlert");
        assertThat(d.messages().get("D").required()).containsExactly(11, 1, 55, 54, 60, 38, 40);
        assertThat(d.messages().get("D").allowed()).as("the Parties component expanded").contains(453, 448, 447, 452, 5001);
        assertThat(d.header()).containsExactly(8, 9, 35, 49, 56, 34, 52);
        assertThat(d.envelope()).contains(43, 122, 10);
        assertThat(d.groups()).containsEntry(453, 448);
        assertThat(d.members().get(453)).containsExactly(447, 448, 452);
        assertThat(d.fields().get(5001).enums()).containsKeys("VWAP", "TWAP", "POV");
        assertThat(FixDict.parse("<html><body>not a dictionary</body></html>")).isNull();
        assertThat(FixDict.unescape("a&amp;b&#65;&#x42;&lt;")).isEqualTo("a&bAB<");
    }

    @Test
    void checksAgainstACounterpartyDictionary() throws Exception {
        FixLog log = FixLog.analyse(Logs.all().get("dictionary"), Logs.options("dictionary"));
        List<String> order = codes(log.messages().get(2));
        assertThat(order).contains("enum", "not-in-message", "dict-unknown").doesNotContain("unknown-tag");
        assertThat(codes(log.messages().get(3))).as("TestRequest is not in this dictionary").contains("dict-type");
        assertThat(codes(log.messages().get(4))).as("the counterparty's own message").isEmpty();
        assertThat(codes(log.messages().get(5))).containsExactly("enum");
        assertThat(codes(log.messages().get(6))).as("Symbol is required by this dictionary").containsExactly("missing");
        assertThat(log.messages().get(7).issues()).extracting(Issue::code).contains("group", "missing", "format-float");
        assertThat(FixLog.analyse(Logs.all().get("dictionary")).messages().get(4).issues()).extracting(Issue::code).contains("custom-type");
    }

    @Test
    void orderLifecycle() throws Exception {
        FixLog log = FixLog.analyse(Logs.all().get("lifecycle"));
        List<FixMessage> m = log.messages();
        assertThat(codes(m.get(5))).contains("fill-no-last");
        assertThat(codes(m.get(6))).contains("cum-last");
        assertThat(codes(m.get(7))).contains("dup-execid");
        assertThat(codes(m.get(8))).contains("cum-down");
        assertThat(codes(m.get(10))).as("a resent report is not judged").doesNotContain("dup-execid", "after-final", "cum-last");
        assertThat(codes(m.get(11))).contains("after-final");
        assertThat(codes(m.get(12))).as("a trade cancel may lower CumQty").doesNotContain("cum-down", "after-final");
        assertThat(codes(m.get(13))).as("the trade cancel reopened the order").doesNotContain("after-final", "cum-last");
        assertThat(codes(m.get(15))).containsExactly("no-answer");
        assertThat(codes(m.get(17))).as("answered by a cancel reject").doesNotContain("no-answer");
        assertThat(codes(m.get(19))).as("answered by a business reject").doesNotContain("no-answer");
        assertThat(codes(m.get(21))).as("nothing came back at all").doesNotContain("no-answer");
        Order first = log.orders().getFirst();
        assertThat(first.steps()).first().satisfies(s -> assertThat(s.kind()).isEqualTo("D"));
        assertThat(first.steps().get(1).kind()).isEqualTo("8-0");
        assertThat(first.finalState()).isEqualTo("2");
    }

    @Test
    void mifidOrderRecordKeeping() throws Exception {
        FixLog log = FixLog.analyse(Logs.all().get("mifid"), Logs.options("mifid"));
        List<FixMessage> m = log.messages();
        assertThat(codes(m.get(0))).as("capacity, client, trader with a qualifier").doesNotContain("mifid-capacity", "mifid-exec", "mifid-client", "mifid-qualifier");
        assertThat(codes(m.get(1))).containsExactly("mifid-capacity", "mifid-exec", "no-answer");
        assertThat(codes(m.get(2))).containsExactly("unknown-tag", "mifid-qualifier", "no-answer");
        assertThat(codes(m.get(3))).contains("mifid-client", "mifid-qualifier-value", "mifid-shortcode");
        assertThat(FixLog.parties(m.get(4))).extracting(FixLog.Party::qual).as("2376 after the nested sub-IDs").containsExactly(null, "24");
        assertThat(codes(m.get(5))).contains("mifid-exec", "mifid-decision", "mifid-shortcode");
        assertThat(codes(m.get(7))).as("execution reports are not checked").noneMatch(c -> c.startsWith("mifid"));
        assertThat(FixLog.analyse(Logs.all().get("mifid")).messages()).allSatisfy(x -> assertThat(codes(x)).noneMatch(c -> c.startsWith("mifid")));
    }

    @Test
    void quickFixJCode() throws Exception {
        FixLog groups = FixLog.analyse(Logs.all().get("groups"));
        String code = FixLog.quickfixj(groups.messages().getFirst());
        assertThat(code).contains("quickfix.fix44.NewOrderSingle msg = new quickfix.fix44.NewOrderSingle();")
                .contains("quickfix.Group group2 = new quickfix.Group(NoPartyIDs.FIELD, PartyID.FIELD);")
                .contains("group1.setString(PartyRole.FIELD, \"1\");")
                .as("NoPartyIDs says 2: the third party is left in the body").contains("msg.setString(PartyID.FIELD, \"P3\");")
                .contains("msg.setString(Symbol.FIELD, \"AIR.PA\");")
                .doesNotContain("group3", "MsgSeqNum");
        FixLog dict = FixLog.analyse(Logs.all().get("dictionary"), Logs.options("dictionary"));
        assertThat(FixLog.quickfixj(dict.messages().get(4))).contains("quickfix.Message msg = new quickfix.Message();")
                .contains("// FIX 4.4, BrokerAlert (35=U1)").contains("msg.setString(5003, \"2\"); // AlertLevel");
        assertThat(FixLog.quickfixj(FixLog.analyse(Logs.all().get("rawdata")).messages().getFirst())).contains("\"****\"").doesNotContain("pwd");
        assertThat(FixLog.javaString("a\"b\\c\u0001")).isEqualTo("\"a\\\"b\\\\c\\u0001\"");
    }

    @Test
    void diffOfTwoMessages() throws Exception {
        FixLog log = FixLog.analyse(Logs.all().get("groups"));
        List<FixLog.DiffRow> rows = FixLog.diff(log.messages().get(0), log.messages().get(1));
        assertThat(rows).filteredOn(r -> r.tag() == 11).singleElement().satisfies(r -> assertThat(r.kind()).isEqualTo("changed"));
        assertThat(rows).filteredOn(r -> r.tag() == 448).extracting(FixLog.DiffRow::kind).containsExactly("a", "a", "a");
        assertThat(rows).filteredOn(r -> r.tag() == 55).extracting(FixLog.DiffRow::kind).containsExactly("same", "b");
        assertThat(rows).filteredOn(r -> r.tag() == 34).singleElement().satisfies(r -> assertThat(r.session()).isTrue());
    }

    @Test
    void anonymisedCopyKeepsTheChainsAndRecomputesTheTrailer() throws Exception {
        FixLog log = FixLog.analyse(Logs.sample());
        List<String> anon = FixLog.anonymise(log.messages());
        assertThat(anon.get(0)).contains("49=FIRM1|56=FIRM2|").contains("554=****|").doesNotContain("trader01");
        assertThat(anon.get(5)).as("OrigClOrdID and ClOrdID share pseudonyms").contains("11=ORD2|41=ORD1|");
        FixLog again = FixLog.analyse(String.join("\n", anon));
        assertThat(again.messages()).allSatisfy(m -> assertThat(codes(m)).doesNotContain("checksum", "bodylength"));
    }
}
