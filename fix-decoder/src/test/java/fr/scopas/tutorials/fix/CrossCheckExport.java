package fr.scopas.tutorials.fix;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import fr.scopas.tutorials.fix.FixMessage.Issue;

/**
 * Writes the Java answers to build/crosscheck so that the browser decoder (public/js/fix-check.js on scopas.fr) can be
 * compared with them: node scripts/fix-crosscheck.js must report that every case matches. For each case: the log
 * (.log), the issues per message (.issues), the orders (.orders) and their steps (.steps), the repaired and anonymised
 * copies (.repair, .anon), the corrections (.fixed), the QuickFIX/J code of each message (.qfj, blocks separated by a
 * line ----) and the comparison of each message with the next (.diff). The case "dictionary" runs with
 * dictionary-sample.xml (copied as dictionary.xml, its summary in dictionary.dict), "mifid" with the MiFID II checks
 * (Logs.options; the script has the same map). dictionary.tsv holds the built-in dictionary, so that a change on one
 * side only is caught too.
 */
class CrossCheckExport {

    /** level:code, then the tag and the expected value when the issue has them, then role, state and n. */
    static String key(Issue i) {
        StringBuilder sb = new StringBuilder(i.level()).append(':').append(i.code());
        if (i.vars().containsKey("tag")) {
            sb.append(':').append(i.vars().get("tag"));
        }
        if (i.vars().containsKey("want")) {
            sb.append(':').append(i.vars().get("want"));
        }
        for (String k : List.of("role", "state", "n")) {
            if (i.vars().containsKey(k)) {
                sb.append(':').append(k).append('=').append(i.vars().get(k));
            }
        }
        return sb.toString();
    }

    static String ms(Double d) {
        return d == null ? "" : String.format(Locale.ROOT, "%.3f", d);
    }

    static String s(Object o) {
        return o == null ? "" : o.toString();
    }

    static String list(java.util.Collection<Integer> c) {
        return c.toString();
    }

    @Test
    void export() throws IOException {
        Path dir = Path.of("build", "crosscheck");
        Files.createDirectories(dir);
        for (Map.Entry<String, String> c : Logs.all().entrySet()) {
            String name = c.getKey();
            FixLog log = FixLog.analyse(c.getValue(), Logs.options(name));
            Files.writeString(dir.resolve(name + ".log"), c.getValue(), StandardCharsets.UTF_8);
            List<String> issues = new ArrayList<>();
            for (FixMessage m : log.messages()) {
                List<String> keys = new ArrayList<>(m.issues().stream().map(CrossCheckExport::key).sorted().toList());
                issues.add(m.n() + "\t" + s(m.type()) + "\t" + m.version().label() + "\t" + s(m.ref()) + "\t" + String.join(",", keys));
            }
            Files.write(dir.resolve(name + ".issues"), issues, StandardCharsets.UTF_8);
            List<String> orders = new ArrayList<>();
            List<String> steps = new ArrayList<>();
            for (Order o : log.orders()) {
                orders.add(String.join("\t", o.id(), s(o.symbol()), s(o.status()), s(o.cum()), s(o.avg()), ms(o.ack()), s(o.cxlReject()),
                        s(o.rejectedBy()), o.events().stream().map(String::valueOf).reduce((a, b) -> a + "," + b).orElse("")));
                StringBuilder sb = new StringBuilder(o.id());
                for (Order.Step st : o.steps()) {
                    sb.append('\t').append(String.join(":", String.valueOf(st.n()), st.kind(), st.st(), st.cum(), st.last(), st.px()));
                }
                steps.add(sb.toString());
            }
            Files.write(dir.resolve(name + ".orders"), orders, StandardCharsets.UTF_8);
            Files.write(dir.resolve(name + ".steps"), steps, StandardCharsets.UTF_8);
            Files.write(dir.resolve(name + ".repair"),
                    log.messages().stream().map(m -> FixLog.serialise(m.fields(), '|', true)).toList(), StandardCharsets.UTF_8);
            Files.write(dir.resolve(name + ".anon"), FixLog.anonymise(log.messages()), StandardCharsets.UTF_8);
            List<String> fixed = new ArrayList<>();
            for (FixMessage m : log.messages()) {
                if (m.issues().stream().allMatch(i -> i.level().equals("info"))) {
                    continue;
                }
                FixLog.Suggestion sg = FixLog.suggest(m);
                fixed.add(m.n() + "\t" + sg.same() + "\t" + sg.line() + "\t" + sg.changed() + "\t" + sg.removed() + "\t" + String.join(" || ", sg.extra()));
            }
            Files.write(dir.resolve(name + ".fixed"), fixed, StandardCharsets.UTF_8);
            Files.writeString(dir.resolve(name + ".qfj"),
                    String.join("\n----\n", log.messages().stream().map(FixLog::quickfixj).toList()), StandardCharsets.UTF_8);
            List<String> diff = new ArrayList<>();
            for (int i = 0; i + 1 < log.messages().size(); i++) {
                for (FixLog.DiffRow r : FixLog.diff(log.messages().get(i), log.messages().get(i + 1))) {
                    diff.add(String.join("\t", (i + 1) + "-" + (i + 2), String.valueOf(r.tag()), s(r.a()), s(r.b()), r.kind(), String.valueOf(r.session())));
                }
            }
            Files.write(dir.resolve(name + ".diff"), diff, StandardCharsets.UTF_8);
        }

        String xml = Logs.dictionaryXml();
        Files.writeString(dir.resolve("dictionary.xml"), xml, StandardCharsets.UTF_8);
        Files.write(dir.resolve("dictionary.dict"), summary(FixDict.parse(xml)), StandardCharsets.UTF_8);

        List<String> dict = new ArrayList<>();
        new TreeMap<>(FixDictionary.NAMES).forEach((t, n) -> dict.add("F\t" + t + "\t" + n));
        new TreeMap<>(FixDictionary.NAMES_42).forEach((t, n) -> dict.add("F42\t" + t + "\t" + n));
        new TreeMap<>(FixDictionary.ENUMS).forEach((t, e) -> new TreeMap<>(e).forEach((v, n) -> dict.add("E\t" + t + "\t" + v + "\t" + n)));
        new TreeMap<>(FixDictionary.REQUIRED).forEach((t, r) -> dict.add("REQUIRED\t" + t + "\t" + r.stream().sorted().toList()));
        new TreeMap<>(FixDictionary.ANONYMISED).forEach((t, g) -> dict.add("ANON\t" + t + "\t" + g));
        Map<String, java.util.Set<?>> sets = Map.of("STRICT", FixDictionary.STRICT, "INT", FixDictionary.INT, "FLOAT", FixDictionary.FLOAT,
                "TIMESTAMP", FixDictionary.TIMESTAMP, "SECRET", FixDictionary.SECRET, "LENGTH", FixDictionary.LENGTH, "SESSION", FixDictionary.SESSION);
        new TreeMap<>(sets).forEach((k, v) -> dict.add("SET\t" + k + "\t" + v.stream().map(Object::toString).sorted().toList()));
        new TreeMap<>(FixDictionary.DATA).forEach((t, l) -> dict.add("DATA\t" + t + "\t" + l));
        java.util.Collections.sort(dict);
        Files.write(dir.resolve("dictionary.tsv"), dict, StandardCharsets.UTF_8);
    }

    /** A counterparty dictionary as sorted lines: what it says about every field, message and group. */
    static List<String> summary(FixDict d) {
        List<String> out = new ArrayList<>();
        out.add("begin\t" + d.begin());
        out.add("label\t" + d.label());
        out.add("count\t" + d.fieldCount() + "\t" + d.messageCount());
        out.add("header\t" + list(d.header()));
        out.add("envelope\t" + list(d.envelope().stream().sorted().toList()));
        d.groups().forEach((t, first) -> out.add("group\t" + t + "\t" + first));
        d.members().forEach((t, m) -> out.add("members\t" + t + "\t" + list(m)));
        d.messages().forEach((t, m) -> out.add("message\t" + t + "\t" + m.name() + "\t" + list(m.required()) + "\t"
                + list(m.allowed().stream().sorted().toList())));
        d.fields().forEach((t, f) -> out.add("field\t" + t + "\t" + f.name() + "\t" + f.type() + "\t"
                + String.join(",", f.enums().keySet().stream().sorted().toList())));
        java.util.Collections.sort(out);
        return out;
    }
}
