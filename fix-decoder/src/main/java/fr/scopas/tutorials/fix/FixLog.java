package fr.scopas.tutorials.fix;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import fr.scopas.tutorials.fix.FixMessage.Field;
import fr.scopas.tutorials.fix.FixMessage.Issue;
import fr.scopas.tutorials.fix.FixMessage.Version;

/**
 * Reads FIX messages out of a log, as it comes (SOH, |, ^A, &lt;SOH&gt;, ^, ; or space delimiters, log prefixes ignored),
 * and checks them the way a FIX engine would: header and trailer order, BodyLength and CheckSum, required fields,
 * formats, enumerations, duplicate tags, repeating group counts, version-specific fields. Across the log: sequence
 * numbers per direction, silences longer than HeartBtInt, rejects linked to the message they reject, unanswered test
 * requests, and each order's life with execution consistency (CumQty + LeavesQty, overfills, AvgPx) and the
 * acknowledgement latency. Also: a repaired copy (BodyLength and CheckSum recomputed) and an anonymised copy.
 *
 * Same rules as the browser decoder on https://scopas.fr/en/tools/fix-message-decoder/ (the cross-check compares both).
 */
public record FixLog(List<FixMessage> messages, List<Order> orders) {

    public static final char SOH = '\u0001';

    private static final Pattern START = Pattern.compile("8=FIXT?\\.\\d\\.\\d(?:SP\\d)?");
    private static final Pattern SOH_ALIASES = Pattern.compile("\\^A|<SOH>|\\[SOH\\]|\\\\x01|\\\\u0001|\\\\001|␁");
    private static final Pattern TAG = Pattern.compile("\\d{1,9}");
    private static final Pattern DIGITS = Pattern.compile("\\d+");
    private static final Pattern INTEGER = Pattern.compile("-?\\d+");
    private static final Pattern DECIMAL = Pattern.compile("-?(\\d+\\.?\\d*|\\.\\d+)");
    private static final Pattern TIMESTAMP = Pattern.compile("\\d{8}-\\d{2}:\\d{2}:\\d{2}(\\.\\d{3}|\\.\\d{6}|\\.\\d{9})?");
    private static final Pattern TIME = Pattern.compile("(\\d{4})(\\d{2})(\\d{2})-(\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d+))?");
    private static final Pattern NUM_IN_GROUP = Pattern.compile("No[A-Z].*");
    private static final Pattern FIX4 = Pattern.compile("FIX\\.4\\.(\\d)");

    /** BodyLength and CheckSum as an engine computes them, with SOH as the delimiter. */
    public record Lengths(int body, String checksum) {
    }

    // ---------- parsing ----------

    /** Finds every message in a log. */
    public static List<FixMessage> parse(String text) {
        String s = SOH_ALIASES.matcher(text == null ? "" : text).replaceAll(String.valueOf(SOH));
        List<Integer> starts = new ArrayList<>();
        Matcher m = START.matcher(s);
        while (m.find()) {
            if (m.start() == 0 || !Character.toString(s.charAt(m.start() - 1)).matches("[0-9A-Za-z]")) {
                starts.add(m.start());
            }
        }
        List<FixMessage> out = new ArrayList<>();
        for (int k = 0; k < starts.size(); k++) {
            int st = starts.get(k);
            int end = k + 1 < starts.size() ? starts.get(k + 1) : s.length();
            String chunk = s.substring(st, end);
            Matcher vm = START.matcher(chunk);
            vm.lookingAt();
            if (vm.end() >= chunk.length()) {
                continue;
            }
            char delim = chunk.charAt(vm.end());
            if (delim == '\n' || delim == '\r') {
                continue;
            }
            int lineStart = s.lastIndexOf('\n', st - 1) + 1;
            List<Field> fields = new ArrayList<>();
            List<String> malformed = new ArrayList<>();
            boolean complete = false;
            int pos = 0;
            Integer dataLen = null;
            while (pos < chunk.length()) {
                int eq = chunk.indexOf('=', pos);
                if (eq < 0) {
                    break;
                }
                String tagStr = chunk.substring(pos, eq);
                int nl = chunk.indexOf('\n', pos);
                if (!TAG.matcher(tagStr).matches()) {
                    if (nl >= 0 && nl < eq) {
                        break; // the line ended: truncated message
                    }
                    int nd = chunk.indexOf(delim, pos);
                    malformed.add(chunk.substring(pos, nd < 0 ? chunk.length() : nd));
                    if (nd < 0) {
                        break;
                    }
                    pos = nd + 1;
                    continue;
                }
                int tag = Integer.parseInt(tagStr);
                String value;
                int next;
                if (FixDictionary.DATA.containsKey(tag) && dataLen != null) {
                    value = chunk.substring(eq + 1, Math.min(chunk.length(), eq + 1 + dataLen));
                    next = eq + 1 + dataLen + 1;
                } else {
                    int d = chunk.indexOf(delim, eq + 1);
                    int n2 = chunk.indexOf('\n', eq + 1);
                    int e = d;
                    if (e < 0 || (n2 >= 0 && n2 < e)) {
                        e = n2 >= 0 ? n2 : chunk.length();
                    }
                    value = chunk.substring(eq + 1, e);
                    if (value.endsWith("\r")) {
                        value = value.substring(0, value.length() - 1);
                    }
                    next = e + 1;
                    if (e == n2) {
                        fields.add(new Field(tag, tag == 10 ? first3(value.trim()) : value));
                        complete = tag == 10;
                        break;
                    }
                }
                dataLen = FixDictionary.LENGTH.contains(tag) && DIGITS.matcher(value).matches()
                        ? (int) Math.min(Integer.MAX_VALUE / 2, Long.parseLong(value.length() > 18 ? "999999999" : value)) : null;
                if (tag == 10) {
                    fields.add(new Field(tag, first3(value.trim())));
                    complete = true;
                    break;
                }
                fields.add(new Field(tag, value));
                pos = next;
            }
            out.add(new FixMessage(out.size() + 1, delim, fields, malformed, complete, s.substring(lineStart, st).trim()));
        }
        return out;
    }

    private static String first3(String s) {
        return s.length() > 3 ? s.substring(0, 3) : s;
    }

    private static String get(List<Field> fields, int tag) {
        for (Field f : fields) {
            if (f.tag() == tag) {
                return f.value();
            }
        }
        return null;
    }

    /** BodyLength and CheckSum of fields, with SOH as the delimiter whatever the log used. */
    public static Lengths lengths(List<Field> fields) {
        int i9 = -1;
        int i10 = fields.size();
        for (int i = 0; i < fields.size(); i++) {
            if (fields.get(i).tag() == 9 && i9 < 0) {
                i9 = i;
            }
            if (fields.get(i).tag() == 10) {
                i10 = i;
                break;
            }
        }
        int body = 0;
        long sum = 0;
        for (int i = 0; i < i10; i++) {
            byte[] b = (fields.get(i).tag() + "=" + fields.get(i).value()).getBytes(StandardCharsets.UTF_8);
            for (byte x : b) {
                sum += x & 0xff;
            }
            sum += 1;
            if (i9 >= 0 && i > i9) {
                body += b.length + 1;
            }
        }
        return new Lengths(body, String.format("%03d", sum % 256));
    }

    /** Writes fields back; with repair, BodyLength and CheckSum are recomputed. */
    public static String serialise(List<Field> fields, char delim, boolean repair) {
        List<Field> f = new ArrayList<>(fields);
        if (repair) {
            f.removeIf(x -> x.tag() == 10);
            List<Field> probe = new ArrayList<>(f);
            probe.add(new Field(10, "000"));
            for (int i = 0; i < f.size(); i++) {
                if (f.get(i).tag() == 9) {
                    f.set(i, new Field(9, String.valueOf(lengths(probe).body())));
                    break;
                }
            }
            probe = new ArrayList<>(f);
            probe.add(new Field(10, "000"));
            f.add(new Field(10, lengths(probe).checksum()));
        }
        StringBuilder sb = new StringBuilder();
        for (Field x : f) {
            sb.append(x.tag()).append('=').append(x.value()).append(delim);
        }
        return sb.toString();
    }

    // ---------- version ----------

    static Version version(FixMessage msg, Map<String, String> defaults) {
        String b = Objects.requireNonNullElse(msg.get(8), "");
        String appl = firstNonEmpty(msg.get(1128), msg.get(1137));
        if (b.equals("FIXT.1.1")) {
            String key = Objects.requireNonNullElse(msg.get(49), "") + ">" + Objects.requireNonNullElse(msg.get(56), "");
            String v = appl != null ? appl : defaults.get(key);
            String label = v != null && FixDictionary.ENUMS.get(1128).containsKey(v) ? FixDictionary.ENUMS.get(1128).get(v) : "FIX 5.0+";
            return new Version(b, v, label, v != null && DIGITS.matcher(v).matches() && v.length() < 9 ? Integer.parseInt(v) : 7);
        }
        Matcher r = FIX4.matcher(b);
        return new Version(b, null, b.replaceFirst("FIX\\.", "FIX "), r.matches() ? Integer.parseInt(r.group(1)) + 2 : 0);
    }

    private static String firstNonEmpty(String a, String b) {
        if (a != null && !a.isEmpty()) {
            return a;
        }
        return b != null && !b.isEmpty() ? b : null;
    }

    private static boolean truthy(String s) {
        return s != null && !s.isEmpty();
    }

    private static boolean isNum(String s) {
        return s != null && DECIMAL.matcher(s).matches();
    }

    /** JavaScript's unary plus on a string, for the BodyLength comparison. */
    private static double jsNumber(String s) {
        String t = s.trim();
        if (t.isEmpty()) {
            return 0;
        }
        if (t.matches("[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?")) {
            return Double.parseDouble(t);
        }
        return Double.NaN;
    }

    /** JavaScript's parseInt(s, 10): leading spaces, a sign, then digits; null when there is no digit. */
    private static Long jsParseInt(String s) {
        if (s == null) {
            return null;
        }
        Matcher m = Pattern.compile("^\\s*([+-]?\\d+)").matcher(s);
        if (!m.find()) {
            return null;
        }
        String d = m.group(1);
        return d.replace("+", "").replace("-", "").length() > 15 ? Long.MAX_VALUE / 4 : Long.parseLong(d.replace("+", ""));
    }

    private static boolean isGroupCount(int tag) {
        String name = FixDictionary.NAMES.get(tag);
        return name != null && NUM_IN_GROUP.matcher(name).matches();
    }

    /** A NumInGroup field: a group of the dictionary when one is set, else a built-in No... field. */
    static boolean isCount(int tag, Version v) {
        if (v != null && v.dict() != null && v.dict().groups().containsKey(tag)) {
            return true;
        }
        return isGroupCount(tag);
    }

    private static final List<String> INT_TYPES = List.of("INT", "LENGTH", "SEQNUM", "NUMINGROUP", "TAGNUM", "DAYOFMONTH");
    private static final List<String> FLOAT_TYPES = List.of("FLOAT", "PRICE", "QTY", "QUANTITY", "AMT", "PRICEOFFSET", "PERCENTAGE");

    /** The format to check (int, float, time or empty): from the dictionary when it knows the field, else built in. */
    static String kindOf(int tag, Version v) {
        FixDict.DictField df = v != null && v.dict() != null ? v.dict().fields().get(tag) : null;
        if (df != null) {
            return INT_TYPES.contains(df.type()) ? "int" : FLOAT_TYPES.contains(df.type()) ? "float" : df.type().equals("UTCTIMESTAMP") ? "time" : "";
        }
        return FixDictionary.INT.contains(tag) ? "int" : FixDictionary.FLOAT.contains(tag) ? "float" : FixDictionary.TIMESTAMP.contains(tag) ? "time" : "";
    }

    /** The name of a field: the dictionary's first, the FIX 4.2 name up to FIX 4.2, then the built-in one. */
    static String nameOf(int tag, Version v) {
        if (v != null && v.dict() != null && v.dict().fields().containsKey(tag)) {
            return v.dict().fields().get(tag).name();
        }
        if (v != null && v.rank() <= 4 && FixDictionary.NAMES_42.containsKey(tag)) {
            return FixDictionary.NAMES_42.get(tag);
        }
        String n = FixDictionary.NAMES.get(tag);
        if (n != null && !n.isEmpty()) {
            return n;
        }
        return tag >= 5000 && tag <= 9999 ? "user-defined" : tag >= 10000 ? "user-defined (internal)" : "?";
    }

    // ---------- checks of one message ----------

    private static Map<String, Object> vars(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    static void checkMessage(FixMessage msg, Version v) {
        List<Issue> is = msg.issues;
        List<Field> f = msg.fields;
        List<Integer> tags = f.stream().map(Field::tag).toList();
        for (String x : msg.malformed) {
            is.add(new Issue("error", "malformed", vars("text", x.length() > 40 ? x.substring(0, 40) : x)));
        }
        if (!msg.complete) {
            is.add(new Issue("error", "truncated", vars()));
        }
        if (tags.size() < 3 || tags.get(0) != 8 || tags.get(1) != 9 || tags.get(2) != 35) {
            is.add(new Issue("error", "order", vars()));
        }
        if (msg.complete && tags.get(tags.size() - 1) != 10) {
            is.add(new Issue("error", "order", vars()));
        }
        Lengths len = lengths(f);
        String bl = msg.get(9);
        String cs = msg.get(10);
        if (bl != null && msg.complete && jsNumber(bl) != len.body()) {
            is.add(new Issue("error", "bodylength", vars("given", bl, "want", len.body())));
        }
        if (cs != null && !cs.equals(len.checksum())) {
            is.add(new Issue("error", "checksum", vars("given", cs, "want", len.checksum())));
        }

        String type = msg.get(35);
        FixDict dict = v.dict();
        FixDict.DictMessage dm = dict != null && type != null ? dict.messages().get(type) : null;
        if (dict != null) {
            if (type != null && dm == null) {
                is.add(new Issue("warn", "dict-type", vars("type", type)));
            }
        } else if (type != null && !FixDictionary.ENUMS.get(35).containsKey(type)) {
            is.add(new Issue("info", "custom-type", vars("type", type)));
        }
        List<Integer> head = dict != null && !dict.header().isEmpty()
                ? dict.header().stream().filter(t -> !List.of(8, 9, 35, 10).contains(t)).toList() : List.of(49, 56, 34, 52);
        for (int t : head) {
            if (!tags.contains(t)) {
                is.add(new Issue("error", "missing", vars("tag", t, "name", nameOf(t, v))));
            }
        }
        List<Integer> req = new ArrayList<>(dm != null ? dm.required() : type != null ? FixDictionary.REQUIRED.getOrDefault(type, List.of()) : List.of());
        String ordType = Objects.requireNonNullElse(msg.get(40), "");
        boolean newOrReplace = "D".equals(type) || "G".equals(type);
        if (dm == null && "8".equals(type) && v.rank() <= 4) {
            req.add(20);
        }
        if (newOrReplace && ordType.matches("[24]")) {
            req.add(44);
        }
        if (newOrReplace && ordType.matches("[34]")) {
            req.add(99);
        }
        if ((newOrReplace || "F".equals(type)) && !tags.contains(55) && !tags.contains(48)) {
            is.add(new Issue("error", "missing", vars("tag", 55, "name", "Symbol / SecurityID")));
        }
        if (newOrReplace && !tags.contains(38) && !tags.contains(152)) {
            is.add(new Issue("error", "missing", vars("tag", 38, "name", "OrderQty / CashOrderQty")));
        }
        for (int t : req) {
            if (!tags.contains(t) && !(dm != null && head.contains(t))) {
                is.add(new Issue("error", "missing", vars("tag", t, "name", nameOf(t, v))));
            }
        }

        // repeated tags: allowed only after a NumInGroup field
        int firstGroup = -1;
        for (int i = 0; i < tags.size(); i++) {
            if (isCount(tags.get(i), v)) {
                firstGroup = i;
                break;
            }
        }
        Map<Integer, Integer> seen = new HashMap<>();
        for (int i = 0; i < f.size(); i++) {
            Field x = f.get(i);
            if (x.value().isEmpty()) {
                is.add(new Issue("error", "empty", vars("tag", x.tag(), "name", nameOf(x.tag(), v))));
            }
            Integer at = seen.get(x.tag());
            if (at != null && (firstGroup < 0 || i < firstGroup || at < firstGroup)) {
                is.add(new Issue("error", "duplicate", vars("tag", x.tag(), "name", nameOf(x.tag(), v))));
            }
            seen.putIfAbsent(x.tag(), i);
        }
        // NumInGroup counts: entries start with the dictionary's first member, else the field right after the count
        for (int i = 0; i < f.size(); i++) {
            Field x = f.get(i);
            if (!isCount(x.tag(), v) || x.tag() == 0) {
                continue;
            }
            Long k = jsParseInt(x.value());
            if (k == null || k <= 0 || i + 1 >= f.size()) {
                continue;
            }
            int first = dict != null && dict.groups().containsKey(x.tag()) ? dict.groups().get(x.tag()) : f.get(i + 1).tag();
            int count = 0;
            for (int j = i + 1; j < f.size(); j++) {
                if (f.get(j).tag() == x.tag() || f.get(j).tag() == 10) {
                    break;
                }
                if (f.get(j).tag() == first) {
                    count++;
                }
            }
            if (count != k) {
                is.add(new Issue("warn", "group", vars("tag", x.tag(), "name", nameOf(x.tag(), v), "given", k, "want", count)));
            }
        }
        for (Field x : f) {
            if (x.value().isEmpty()) {
                continue;
            }
            int t = x.tag();
            String kd = kindOf(t, v);
            FixDict.DictField df = dict != null ? dict.fields().get(t) : null;
            if (kd.equals("int") && !INTEGER.matcher(x.value()).matches()) {
                is.add(new Issue("error", "format-int", vars("tag", t, "name", nameOf(t, v), "value", x.value())));
            }
            if (kd.equals("float") && !DECIMAL.matcher(x.value()).matches()) {
                is.add(new Issue("error", "format-float", vars("tag", t, "name", nameOf(t, v), "value", x.value())));
            }
            if (kd.equals("time") && !TIMESTAMP.matcher(x.value()).matches()) {
                is.add(new Issue("error", "format-time", vars("tag", t, "name", nameOf(t, v), "value", x.value())));
            }
            if (df != null) {
                // MULTIPLEVALUESTRING, MULTIPLECHARVALUE...: space-separated values, each checked
                List<String> parts = df.type().startsWith("MULTIPLE") ? List.of(x.value().split(" ", -1)) : List.of(x.value());
                if (!df.enums().isEmpty() && parts.stream().anyMatch(p -> !df.enums().containsKey(p))) {
                    is.add(new Issue("warn", "enum", vars("tag", t, "name", df.name(), "value", x.value())));
                }
            } else if (dict == null && FixDictionary.STRICT.contains(t) && !FixDictionary.ENUMS.get(t).containsKey(x.value())) {
                is.add(new Issue("warn", "enum", vars("tag", t, "name", nameOf(t, v), "value", x.value())));
            }
            if (dict != null) {
                if (df == null) {
                    is.add(new Issue("warn", "dict-unknown", vars("tag", t)));
                } else if (dm != null && !dm.allowed().contains(t) && !dict.envelope().contains(t)) {
                    is.add(new Issue("warn", "not-in-message", vars("tag", t, "name", df.name(), "type", dm.name())));
                }
            } else if (!FixDictionary.NAMES.containsKey(t) && t < 5000) {
                is.add(new Issue("info", "unknown-tag", vars("tag", t)));
            }
        }
        // execution report: quantities must add up
        if ("8".equals(type) && isNum(msg.get(38)) && isNum(msg.get(14)) && isNum(msg.get(151))) {
            double q = Double.parseDouble(msg.get(38));
            double cum = Double.parseDouble(msg.get(14));
            double leaves = Double.parseDouble(msg.get(151));
            String st = msg.get(39);
            if (cum > q + 1e-9) {
                is.add(new Issue("error", "overfill", vars("cum", msg.get(14), "qty", msg.get(38))));
            } else if (!List.of("3", "4", "8", "C").contains(Objects.requireNonNullElse(st, "")) && Math.abs(cum + leaves - q) > 1e-9) {
                is.add(new Issue("warn", "qty-sum", vars("cum", msg.get(14), "leaves", msg.get(151), "qty", msg.get(38))));
            }
            if ("2".equals(st) && leaves != 0) {
                is.add(new Issue("warn", "filled-leaves", vars("leaves", msg.get(151))));
            }
        }
        // version-specific
        String et = msg.get(150);
        if (v.rank() >= 5 && ("1".equals(et) || "2".equals(et))) {
            is.add(new Issue("warn", "exectype-old", vars("value", et)));
        }
        if (v.rank() >= 5 && msg.get(20) != null) {
            is.add(new Issue("warn", "exectranstype", vars()));
        }
        if (v.rank() > 0 && v.rank() <= 4 && et != null && et.matches("[FGHIJKL]")) {
            is.add(new Issue("warn", "exectype-new", vars("value", et)));
        }
        if (!v.begin().isEmpty() && !v.begin().equals("FIXT.1.1") && msg.get(1128) != null) {
            is.add(new Issue("warn", "applverid", vars()));
        }
        if (v.begin().equals("FIXT.1.1") && v.appl() == null && !FixDictionary.SESSION.contains(type)) {
            is.add(new Issue("info", "no-applverid", vars()));
        }
        if (!v.begin().matches("FIX\\.4\\.[0-4]|FIXT\\.1\\.1")) {
            is.add(new Issue("warn", "beginstring", vars("value", v.begin())));
        }
        if (tags.stream().anyMatch(FixDictionary.SECRET::contains)) {
            is.add(new Issue("warn", "password", vars()));
        }
    }

    /** SendingTime in milliseconds since 1970 (UTC), or null. */
    static Double millis(String ts) {
        if (ts == null) {
            return null;
        }
        Matcher m = TIME.matcher(ts);
        if (!m.matches()) {
            return null;
        }
        LocalDateTime t = LocalDateTime.of(Integer.parseInt(m.group(1)), 1, 1, 0, 0)
                .plusMonths(Integer.parseInt(m.group(2)) - 1L).plusDays(Integer.parseInt(m.group(3)) - 1L)
                .plusHours(Integer.parseInt(m.group(4))).plusMinutes(Integer.parseInt(m.group(5))).plusSeconds(Integer.parseInt(m.group(6)));
        double ms = t.toEpochSecond(ZoneOffset.UTC) * 1000.0;
        return ms + (m.group(7) != null ? Double.parseDouble("0." + m.group(7)) * 1000 : 0);
    }

    // ---------- the whole log ----------

    /**
     * Options of an analysis: dict, a counterparty's dictionary to check against (null: the built-in one); mifid, also
     * check the MiFID II order record keeping fields (RTS 24) of new and replaced orders.
     */
    public record Options(FixDict dict, boolean mifid) {
        public static final Options NONE = new Options(null, false);
    }

    /** Parses and checks a whole log. */
    public static FixLog analyse(String text) {
        return analyse(text, Options.NONE);
    }

    /** Parses and checks a whole log, with a dictionary or the MiFID II checks. */
    public static FixLog analyse(String text, Options opts) {
        Options o0 = opts == null ? Options.NONE : opts;
        List<FixMessage> msgs = parse(text);
        Map<String, Integer> execIds = new HashMap<>();
        Map<String, String> defaults = new HashMap<>();
        Map<String, Long> expected = new HashMap<>();
        Map<String, Integer> hb = new HashMap<>();
        Map<String, FixMessage> lastByDir = new HashMap<>();
        for (FixMessage m : msgs) {
            String s49 = Objects.requireNonNullElse(m.get(49), "");
            String s56 = Objects.requireNonNullElse(m.get(56), "");
            String key = s49 + ">" + s56;
            String pair = s49.compareTo(s56) <= 0 ? s49 + "|" + s56 : s56 + "|" + s49;
            String type = m.get(35);
            if ("A".equals(type) && truthy(m.get(1137))) {
                defaults.put(key, m.get(1137));
            }
            if ("A".equals(type) && m.get(108) != null && m.get(108).matches("\\d{1,9}")) {
                hb.put(pair, Integer.parseInt(m.get(108)));
            }
            m.dir = key;
            m.type = type;
            m.version = version(m, defaults).withDict(o0.dict());
            m.time = millis(m.get(52));
            checkMessage(m, m.version);
            if (o0.mifid()) {
                m.issues.addAll(mifid(m));
            }
            // silence longer than HeartBtInt plus 20 %: the other side should have sent a TestRequest
            if (m.time != null) {
                FixMessage prev = lastByDir.get(key);
                Integer h = hb.get(pair);
                if (prev != null && h != null && h > 0 && !"5".equals(prev.type) && m.time - prev.time > h * 1200.0) {
                    m.issues.add(new Issue("warn", "silence", vars("s", Math.round((m.time - prev.time) / 100) / 10.0, "hb", h)));
                }
                lastByDir.put(key, m);
            }
            // sequence numbers per direction
            Long seq = jsParseInt(m.get(34));
            boolean poss = "Y".equals(m.get(43));
            if (seq != null) {
                if ("A".equals(type) && "Y".equals(m.get(141))) {
                    expected.put(key, 1L);
                }
                Long want = expected.get(key);
                if (want != null && !poss) {
                    if (seq > want && !("4".equals(type) && !"Y".equals(m.get(123)))) {
                        m.issues.add(new Issue("warn", "seq-gap", vars("want", want, "got", seq)));
                    }
                    if (seq < want) {
                        m.issues.add(new Issue("error", "seq-low", vars("want", want, "got", seq)));
                    }
                }
                if (!poss || want == null || seq >= want) {
                    expected.put(key, seq + 1);
                }
                if ("4".equals(type)) {
                    Long ns = jsParseInt(m.get(36));
                    if (ns != null) {
                        expected.put(key, ns);
                    }
                }
            }
        }

        List<Order> orders = new ArrayList<>();
        Map<String, Order> byClOrd = new HashMap<>();
        Map<String, Order> byOrderId = new HashMap<>();
        for (int i = 0; i < msgs.size(); i++) {
            FixMessage m = msgs.get(i);
            String back = Objects.requireNonNullElse(m.get(56), "") + ">" + Objects.requireNonNullElse(m.get(49), "");
            // rejects: find the message they refer to
            if ("3".equals(m.type) || "j".equals(m.type)) {
                String ref = m.get(45);
                for (int j = i - 1; j >= 0 && ref != null; j--) {
                    if (msgs.get(j).dir.equals(back) && ref.equals(msgs.get(j).get(34))) {
                        m.ref = msgs.get(j).n;
                        break;
                    }
                }
            }
            if ("1".equals(m.type)) {
                String id = m.get(112);
                boolean answered = false;
                boolean other = false;
                for (int k = i + 1; k < msgs.size(); k++) {
                    if (!msgs.get(k).dir.equals(back)) {
                        continue;
                    }
                    other = true;
                    if ("0".equals(msgs.get(k).type) && Objects.equals(msgs.get(k).get(112), id)) {
                        answered = true;
                        break;
                    }
                }
                if (other && !answered) {
                    m.issues.add(new Issue("warn", "testreq", vars("id", id)));
                }
            }
            // orders
            if (!List.of("D", "F", "G", "8", "9", "H").contains(Objects.requireNonNullElse(m.type, ""))) {
                continue;
            }
            String cl = m.get(11);
            String orig = m.get(41);
            String oid = m.get(37);
            Order o = truthy(orig) ? byClOrd.get(orig) : null;
            if (o == null && truthy(cl)) {
                o = byClOrd.get(cl);
            }
            if (o == null && truthy(oid) && !oid.equals("NONE")) {
                o = byOrderId.get(oid);
            }
            if (o == null) {
                if (!truthy(cl) && !truthy(oid)) {
                    continue;
                }
                o = new Order(truthy(cl) ? cl : oid, firstNonEmpty(m.get(55), m.get(48)), m.get(54), m.get(38), m.get(44));
                orders.add(o);
            }
            if (truthy(cl)) {
                byClOrd.put(cl, o);
            }
            if (truthy(orig)) {
                byClOrd.put(orig, o);
            }
            if (truthy(oid) && !oid.equals("NONE")) {
                byOrderId.put(oid, o);
            }
            if (!truthy(o.symbol)) {
                o.symbol = firstNonEmpty(m.get(55), m.get(48));
            }
            if ("D".equals(m.type) && o.sent == null && m.time != null) {
                o.sent = m.time;
                o.sentCl = cl;
            }
            if ("8".equals(m.type) && o.ack == null && o.sent != null && m.time != null) {
                o.ack = m.time - o.sent;
            }
            if ("8".equals(m.type)) {
                lifecycle(m, o, execIds);
                o.status = m.get(39);
                o.cum = m.get(14);
                o.avg = m.get(6);
                // AvgPx against the fills seen in the log, once every fill is there (CumQty = sum of LastQty)
                if (List.of("F", "1", "2").contains(Objects.requireNonNullElse(m.get(150), "")) && isNum(m.get(32)) && isNum(m.get(31))
                        && Double.parseDouble(m.get(32)) > 0) {
                    o.fillQty = o.fillQty + Double.parseDouble(m.get(32));
                    o.fillAmt = o.fillAmt + Double.parseDouble(m.get(32)) * Double.parseDouble(m.get(31));
                }
                if (o.fillQty > 0 && isNum(m.get(6)) && isNum(m.get(14)) && Math.abs(Double.parseDouble(m.get(14)) - o.fillQty) <= 1e-9) {
                    double vwap = o.fillAmt / o.fillQty;
                    if (Math.abs(Double.parseDouble(m.get(6)) - vwap) > 1e-5 * Math.abs(vwap) + 1e-9) {
                        m.issues.add(new Issue("warn", "avgpx", vars("given", m.get(6), "want", Math.round(vwap * 1e6) / 1e6)));
                    }
                }
            }
            if ("9".equals(m.type)) {
                o.cxlReject = m.get(102);
            }
            o.events.add(m.n);
            String et = m.get(150);
            o.steps.add(new Order.Step(m.n, "8".equals(m.type) ? "8-" + (truthy(et) ? et : "?") : m.type, Objects.requireNonNullElse(m.get(39), ""),
                    Objects.requireNonNullElse(m.get(14), ""), Objects.requireNonNullElse(m.get(32), ""), Objects.requireNonNullElse(m.get(31), ""), m.time));
        }
        // order requests with no answer: the other side kept talking but never answered this ClOrdID
        for (int i = 0; i < msgs.size(); i++) {
            FixMessage m = msgs.get(i);
            if (!List.of("D", "F", "G").contains(Objects.requireNonNullElse(m.type, ""))) {
                continue;
            }
            String cl = m.get(11);
            String back = Objects.requireNonNullElse(m.get(56), "") + ">" + Objects.requireNonNullElse(m.get(49), "");
            boolean other = false;
            boolean answered = false;
            for (int k = i + 1; k < msgs.size() && !answered; k++) {
                FixMessage x = msgs.get(k);
                if (!x.dir.equals(back)) {
                    continue;
                }
                other = true;
                if (("8".equals(x.type) || "9".equals(x.type)) && cl != null && cl.equals(x.get(11))) {
                    answered = true;
                }
                if (("3".equals(x.type) || "j".equals(x.type)) && x.ref != null && x.ref == m.n) {
                    answered = true;
                }
            }
            if (other && !answered) {
                m.issues.add(new Issue("warn", "no-answer", vars("id", Objects.requireNonNullElse(cl, ""))));
            }
        }
        for (FixMessage m : msgs) {
            if (m.ref == null) {
                continue;
            }
            FixMessage t = msgs.get(m.ref - 1);
            String cl = t.get(11);
            for (Order o : orders) {
                if (truthy(cl) && o.events.contains(t.n)) {
                    o.rejectedBy = m.n;
                }
            }
        }
        return new FixLog(msgs, orders);
    }

    private static final List<String> FILLS = List.of("F", "1", "2");
    private static final List<String> LIVE_EXEC_TYPES = List.of("0", "1", "2", "4", "5", "F");
    private static final List<String> FINAL_STATES = List.of("2", "4", "8", "C");

    /**
     * An execution report against the order's life so far: news after the order ended, CumQty going down, a fill
     * without LastQty/LastPx, CumQty not the previous one plus LastQty, an ExecID used twice. Resent reports (43 or
     * 97 = Y) are not judged. A trade cancel or correction (150 = H or G) reopens an ended order.
     */
    private static void lifecycle(FixMessage m, Order o, Map<String, Integer> execIds) {
        String et = m.get(150);
        String st = m.get(39);
        boolean resent = "Y".equals(m.get(43)) || "Y".equals(m.get(97));
        String c14 = m.get(14);
        String l32 = m.get(32);
        boolean fill = et != null && FILLS.contains(et);
        if (o.finalState != null && et != null && LIVE_EXEC_TYPES.contains(et) && !resent) {
            m.issues.add(new Issue("warn", "after-final", vars("state", o.finalState, "n", o.finalN)));
        }
        if (o.lastCum != null && isNum(c14) && Double.parseDouble(c14) < Double.parseDouble(o.lastCum) - 1e-9
                && !"H".equals(et) && !"G".equals(et) && !resent) {
            m.issues.add(new Issue("warn", "cum-down", vars("prev", o.lastCum, "cum", c14)));
        }
        if (fill && (!isNum(l32) || !isNum(m.get(31)))) {
            m.issues.add(new Issue("warn", "fill-no-last", vars()));
        } else if (fill && o.lastCum != null && isNum(c14)
                && Math.abs(Double.parseDouble(c14) - (Double.parseDouble(o.lastCum) + Double.parseDouble(l32))) > 1e-9 && !resent) {
            m.issues.add(new Issue("warn", "cum-last", vars("prev", o.lastCum, "last", l32, "cum", c14)));
        }
        String x17 = m.get(17);
        if (x17 != null && !x17.isEmpty() && !x17.equals("0") && !"I".equals(et) && !"3".equals(et) && !resent) {
            if (execIds.containsKey(x17)) {
                m.issues.add(new Issue("warn", "dup-execid", vars("id", x17, "n", execIds.get(x17))));
            } else {
                execIds.put(x17, m.n);
            }
        }
        if (isNum(c14)) {
            o.lastCum = c14;
        }
        if ("G".equals(et) || "H".equals(et)) {
            o.finalState = null;
        }
        if (st != null && FINAL_STATES.contains(st) && o.finalState == null) {
            o.finalState = st;
            o.finalN = m.n;
        }
    }

    // ---------- Parties block ----------

    /** One entry of NoPartyIDs (453): PartyID (448), PartyIDSource (447), PartyRole (452), PartyRoleQualifier (2376). */
    public record Party(String id, String src, String role, String qual) {
    }

    private static final List<Integer> PARTY_SUB_IDS = List.of(802, 523, 803, 1661, 1662);
    private static final List<Integer> PARTY_FIELDS = List.of(447, 452, 2376);

    /**
     * The entries of NoPartyIDs (453): each starts with PartyID (448); PartyIDSource, PartyRole and PartyRoleQualifier
     * belong to the entry they follow. Nested sub-IDs (802) are skipped.
     */
    public static List<Party> parties(FixMessage m) {
        List<String[]> out = new ArrayList<>();
        String[] cur = null;
        boolean inside = false;
        for (Field x : m.fields) {
            int t = x.tag();
            if (t == 453) {
                inside = true;
                continue;
            }
            if (!inside) {
                continue;
            }
            if (t == 448) {
                cur = new String[] {x.value(), null, null, null};
                out.add(cur);
                continue;
            }
            if (cur != null && t == 447) {
                cur[1] = x.value();
            } else if (cur != null && t == 452) {
                cur[2] = x.value();
            } else if (cur != null && t == 2376) {
                cur[3] = x.value();
            } else if (!PARTY_SUB_IDS.contains(t) && t != 10) {
                inside = cur != null && PARTY_FIELDS.contains(t);
            }
        }
        return out.stream().map(p -> new Party(p[0], p[1], p[2], p[3])).toList();
    }

    // ---------- MiFID II order record keeping (RTS 24), on request ----------

    /** PartyRole (452) of the client identification code (RTS 24 field 3). */
    public static final String ROLE_CLIENT = "3";
    /** PartyRole of the execution within the firm (RTS 24 field 5). */
    public static final String ROLE_EXECUTION = "12";
    /** PartyRole of the investment decision within the firm (RTS 24 field 4). */
    public static final String ROLE_DECISION = "122";
    /** OrderCapacity (528) values for which a client is expected. */
    public static final List<String> CAPACITY_FOR_CLIENT = List.of("A", "R", "W");
    /** OrderCapacity values of dealing on own account: an investment decision within the firm is expected. */
    public static final List<String> CAPACITY_OWN_ACCOUNT = List.of("P", "G");
    /** PartyRoleQualifier (2376): 22 algorithm, 24 natural person. */
    public static final List<String> QUALIFIERS = List.of("22", "24");
    /** PartyIDSource (447) accepted for the client (P short code, N LEI) and for the people and algorithms (P). */
    public static final List<String> SOURCES_CLIENT = List.of("P", "N");
    public static final List<String> SOURCES_PEOPLE = List.of("P");

    /**
     * For new and replaced orders (35 = D or G): the trading capacity (528) and the execution within the firm (role
     * 12) as warnings; as notes, the client (role 3) when acting for one, the decision maker (role 122) on own
     * account, the qualifier (2376) of roles 12 and 122, and short codes (447) for roles 3, 12 and 122.
     */
    public static List<Issue> mifid(FixMessage m) {
        List<Issue> is = new ArrayList<>();
        if (!"D".equals(m.type) && !"G".equals(m.type)) {
            return is;
        }
        List<Party> p = parties(m);
        String cap = m.get(528);
        java.util.function.Function<String, List<Party>> role = r -> p.stream().filter(x -> r.equals(x.role())).toList();
        if (cap == null) {
            is.add(new Issue("warn", "mifid-capacity", vars()));
        }
        if (role.apply(ROLE_EXECUTION).isEmpty()) {
            is.add(new Issue("warn", "mifid-exec", vars()));
        }
        if (cap != null && CAPACITY_FOR_CLIENT.contains(cap) && role.apply(ROLE_CLIENT).isEmpty()) {
            is.add(new Issue("info", "mifid-client", vars("cap", cap)));
        }
        if (cap != null && CAPACITY_OWN_ACCOUNT.contains(cap) && role.apply(ROLE_DECISION).isEmpty()) {
            is.add(new Issue("info", "mifid-decision", vars("cap", cap)));
        }
        List<Party> people = new ArrayList<>(role.apply(ROLE_EXECUTION));
        people.addAll(role.apply(ROLE_DECISION));
        for (Party x : people) {
            if (x.qual() == null) {
                is.add(new Issue("info", "mifid-qualifier", vars("role", x.role())));
            } else if (!QUALIFIERS.contains(x.qual())) {
                is.add(new Issue("warn", "mifid-qualifier-value", vars("role", x.role(), "value", x.qual())));
            }
        }
        for (Party x : p) {
            List<String> ok = ROLE_CLIENT.equals(x.role()) ? SOURCES_CLIENT : SOURCES_PEOPLE;
            if ((ROLE_CLIENT.equals(x.role()) || ROLE_EXECUTION.equals(x.role()) || ROLE_DECISION.equals(x.role()))
                    && x.src() != null && !ok.contains(x.src())) {
                is.add(new Issue("info", "mifid-shortcode", vars("role", x.role(), "src", x.src())));
            }
        }
        return is;
    }

    // ---------- QuickFIX/J code ----------

    private static final List<Integer> QFJ_SKIP = List.of(8, 9, 10, 34, 35, 49, 52, 56);
    private static final List<Integer> QFJ_HEADER = List.of(43, 50, 57, 90, 91, 97, 115, 116, 122, 128, 129, 142, 143, 144, 145, 212, 213,
            347, 369, 627, 628, 629, 630, 1128);
    private static final Pattern JAVA_NAME = Pattern.compile("[A-Z][A-Za-z0-9]*");

    static String qfjPackage(Version v) {
        if ("FIXT.1.1".equals(v.begin())) {
            return switch (Objects.requireNonNullElse(v.appl(), "")) {
                case "7" -> "fix50";
                case "8" -> "fix50sp1";
                default -> "fix50sp2";
            };
        }
        Matcher r = Pattern.compile("FIX\\.4\\.([0-4])").matcher(Objects.requireNonNullElse(v.begin(), ""));
        return r.matches() ? "fix4" + r.group(1) : "fix44";
    }

    /** A Java string literal. */
    static String javaString(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '\\' || c == '"') {
                sb.append('\\').append(c);
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\r') {
                sb.append("\\r");
            } else if (c == '\t') {
                sb.append("\\t");
            } else if (c < 0x20 || c == 0x7f) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    /** quickfix.field has a class for the standard fields only: a counterparty's own field goes by its number. */
    static String qfjField(int tag, Version v) {
        String n = nameOf(tag, new Version("", null, "", v.rank()));
        return JAVA_NAME.matcher(n).matches() && FixDictionary.NAMES.containsKey(tag) && tag < 5000 ? n + ".FIELD" : String.valueOf(tag);
    }

    /**
     * The QuickFIX/J code that builds this message: the message class of its version, the header fields the session
     * does not set, body fields with setString (always compiles, whatever the field type), repeating groups as
     * quickfix.Group. The session sets 8, 9, 34, 49, 52, 56 and 10. Passwords are not copied.
     */
    public static String quickfixj(FixMessage m) {
        Version v = m.version != null ? m.version : version(m, Map.of());
        String pkg = qfjPackage(v);
        String type = m.get(35);
        FixDict.DictMessage dm = v.dict() != null && type != null ? v.dict().messages().get(type) : null;
        String name = dm != null ? dm.name() : type != null ? FixDictionary.ENUMS.get(35).get(type) : null;
        name = Objects.requireNonNullElse(name, "");
        boolean known = JAVA_NAME.matcher(name).matches() && type != null && FixDictionary.ENUMS.get(35).containsKey(type);
        String cls = known ? "quickfix." + pkg + "." + name : "quickfix.Message";
        String title = truthy(v.label()) ? v.label() : truthy(v.begin()) ? v.begin() : "FIX";
        List<String> out = new ArrayList<>(List.of("import quickfix.Session;", "import quickfix.field.*;", "",
                "// " + title + (name.isEmpty() ? "" : ", " + name) + " (35=" + (truthy(type) ? type : "?") + ")",
                cls + " msg = new " + cls + "();"));
        if (!known) {
            out.add("msg.getHeader().setString(MsgType.FIELD, " + javaString(Objects.requireNonNullElse(type, "")) + ");");
        }
        List<Field> f = m.fields;
        int g = 0;
        int i = 0;
        while (i < f.size()) {
            Field x = f.get(i);
            if (QFJ_SKIP.contains(x.tag())) {
                i++;
                continue;
            }
            Long k = jsParseInt(x.value());
            if (isCount(x.tag(), v) && k != null && k > 0 && i + 1 < f.size()) {
                int delim = v.dict() != null && v.dict().groups().containsKey(x.tag()) ? v.dict().groups().get(x.tag()) : f.get(i + 1).tag();
                List<Integer> members = v.dict() != null ? v.dict().members().get(x.tag()) : null;
                int j = i + 1;
                List<List<Field>> entries = new ArrayList<>();
                int firstLen = 0;
                while (j < f.size() && f.get(j).tag() != 10) {
                    int t = f.get(j).tag();
                    if (t == delim) {
                        if (entries.size() == k) {
                            break;
                        }
                        entries.add(new ArrayList<>());
                    } else if (entries.isEmpty()) {
                        break;
                    } else if (members != null ? !members.contains(t) : entries.size() == k && entries.get((int) (k - 1)).size() >= firstLen) {
                        break;
                    }
                    entries.getLast().add(f.get(j));
                    if (entries.size() == 1) {
                        firstLen = entries.getFirst().size();
                    }
                    j++;
                }
                for (List<Field> e : entries) {
                    g++;
                    String gv = "group" + g;
                    out.add("quickfix.Group " + gv + " = new quickfix.Group(" + qfjField(x.tag(), v) + ", " + qfjField(delim, v) + ");");
                    for (Field y : e) {
                        qfjSet(out, gv, y, v);
                    }
                    out.add("msg.addGroup(" + gv + ");");
                }
                i = j;
                continue;
            }
            qfjSet(out, QFJ_HEADER.contains(x.tag()) ? "msg.getHeader()" : "msg", x, v);
            i++;
        }
        out.addAll(List.of("", "// the session sets 8, 9, 34, 49, 52, 56 and 10", "Session.sendToTarget(msg, sessionID);"));
        return String.join("\n", out);
    }

    private static void qfjSet(List<String> out, String target, Field x, Version v) {
        boolean secret = FixDictionary.SECRET.contains(x.tag());
        String field = qfjField(x.tag(), v);
        String val = secret ? "\"****\"" : javaString(x.value());
        out.add(target + ".setString(" + field + ", " + val + ");"
                + (secret ? " // masked: set it from your configuration" : field.equals(String.valueOf(x.tag())) ? " // " + nameOf(x.tag(), v) : ""));
    }

    // ---------- comparison of two messages ----------

    /**
     * One row of a comparison: a and b are the values in each message (null when absent); kind is same, changed, a
     * (only in the first) or b (only in the second); session marks fields that always differ (9, 10, 34, 52, 122, 43,
     * 97, 60).
     */
    public record DiffRow(int tag, String a, String b, String kind, boolean session) {
    }

    private static final List<Integer> SESSION_FIELDS = List.of(9, 10, 34, 52, 122, 43, 97, 60);

    /** Compares two messages, fields matched by tag and occurrence (the second 448 with the second 448). */
    public static List<DiffRow> diff(FixMessage a, FixMessage b) {
        Map<String, Field> mb = new HashMap<>();
        List<String> kb = keyed(b.fields, mb);
        List<String> ka = keyed(a.fields, null);
        java.util.Set<String> used = new java.util.HashSet<>();
        List<DiffRow> rows = new ArrayList<>();
        for (int i = 0; i < ka.size(); i++) {
            Field x = a.fields.get(i);
            Field y = mb.get(ka.get(i));
            if (y != null) {
                used.add(ka.get(i));
            }
            rows.add(new DiffRow(x.tag(), x.value(), y == null ? null : y.value(), y == null ? "a" : y.value().equals(x.value()) ? "same" : "changed",
                    SESSION_FIELDS.contains(x.tag())));
        }
        for (int i = 0; i < kb.size(); i++) {
            if (!used.contains(kb.get(i))) {
                Field y = b.fields.get(i);
                rows.add(new DiffRow(y.tag(), null, y.value(), "b", SESSION_FIELDS.contains(y.tag())));
            }
        }
        return rows;
    }

    private static List<String> keyed(List<Field> fields, Map<String, Field> into) {
        Map<Integer, Integer> n = new HashMap<>();
        List<String> keys = new ArrayList<>();
        for (Field x : fields) {
            String key = x.tag() + "#" + n.merge(x.tag(), 1, Integer::sum);
            keys.add(key);
            if (into != null) {
                into.put(key, x);
            }
        }
        return keys;
    }

    // ---------- corrected message ----------

    /**
     * A proposed correction: the corrected line (| delimiter, BodyLength and CheckSum recomputed), its fields, the tags
     * changed or added, the tags removed, and messages the other side should send (a ResendRequest, a Heartbeat).
     * same: true when nothing had to change.
     */
    public record Suggestion(String line, List<Field> fields, List<Integer> changed, List<Integer> removed, List<String> extra, boolean same) {
    }

    private static final List<Integer> HEADER = List.of(49, 56, 34, 52);
    private static final Pattern ISO_TIME = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2}):(\\d{2})(\\.\\d{3}|\\.\\d{6}|\\.\\d{9})?Z?");

    /** Exact decimal difference a - b, never below 0, without trailing zeros. */
    static String decSub(String a, String b) {
        java.math.BigDecimal r = new java.math.BigDecimal(a).subtract(new java.math.BigDecimal(b));
        return r.signum() <= 0 ? "0" : r.stripTrailingZeros().toPlainString();
    }

    /** A number written as JavaScript's String(number) writes it, for the usual values. */
    static String jsNum(Object o) {
        if (o instanceof Double d) {
            if (d == Math.rint(d) && Math.abs(d) < 1e15) {
                return String.valueOf(d.longValue());
            }
            return new java.math.BigDecimal(Double.toString(d)).stripTrailingZeros().toPlainString();
        }
        return String.valueOf(o);
    }

    private static int at(List<Field> f, int tag) {
        for (int i = 0; i < f.size(); i++) {
            if (f.get(i).tag() == tag) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Proposes a correction from the issues found: fields put in order, empty and duplicate fields removed, formats fixed
     * (decimal comma, ISO timestamps), version fixes (150=F, no 20, no 1128 outside FIXT), LeavesQty and AvgPx
     * recomputed, group counts set, missing fields added as &lt;Name&gt; placeholders, a too-low sequence number resent as
     * a possible duplicate, then BodyLength and CheckSum recomputed.
     */
    public static Suggestion suggest(FixMessage m) {
        List<String> codes = m.issues.stream().map(Issue::code).toList();
        List<Field> f = new ArrayList<>(m.fields);
        List<Integer> changed = new ArrayList<>();
        List<Integer> removed = new ArrayList<>();
        java.util.function.IntConsumer mark = t -> {
            if (!changed.contains(t)) {
                changed.add(t);
            }
        };
        java.util.function.BiConsumer<Integer, String> set = (t, v) -> {
            int i = at(f, t);
            if (i >= 0 && !f.get(i).value().equals(v)) {
                f.set(i, new Field(t, v));
                mark.accept(t);
            }
        };
        java.util.function.Consumer<java.util.function.BiPredicate<Field, Integer>> drop = pred -> {
            List<Field> keep = new ArrayList<>();
            for (int i = 0; i < f.size(); i++) {
                if (pred.test(f.get(i), i)) {
                    removed.add(f.get(i).tag());
                } else {
                    keep.add(f.get(i));
                }
            }
            f.clear();
            f.addAll(keep);
        };
        f.removeIf(x -> x.tag() == 10);
        if (codes.contains("order")) {
            List<Field> head = new ArrayList<>();
            for (int t : new int[] {8, 9, 35}) {
                int i = at(f, t);
                if (i >= 0) {
                    head.add(f.get(i));
                }
            }
            List<Field> rest = new ArrayList<>();
            for (Field x : f) {
                if (head.stream().noneMatch(h -> h == x)) {
                    rest.add(x);
                }
            }
            f.clear();
            f.addAll(head);
            f.addAll(rest);
            head.forEach(x -> mark.accept(x.tag()));
        }
        if (at(f, 9) < 0) {
            f.add(at(f, 8) >= 0 ? at(f, 8) + 1 : 0, new Field(9, "0"));
            mark.accept(9);
        }
        if (codes.contains("empty")) {
            drop.accept((x, i) -> x.value().isEmpty());
        }
        if (codes.contains("duplicate")) {
            int fg = -1;
            for (int g = 0; g < f.size(); g++) {
                if (isGroupCount(f.get(g).tag())) {
                    fg = g;
                    break;
                }
            }
            Map<Integer, Integer> seen = new HashMap<>();
            List<Boolean> dup = new ArrayList<>();
            for (int i = 0; i < f.size(); i++) {
                Integer s = seen.get(f.get(i).tag());
                dup.add(s != null && (fg < 0 || i < fg || s < fg));
                seen.putIfAbsent(f.get(i).tag(), i);
            }
            drop.accept((x, i) -> dup.get(i));
        }
        for (int i = 0; i < f.size(); i++) {
            Field x = f.get(i);
            String v = x.value();
            if (FixDictionary.FLOAT.contains(x.tag()) && !v.isEmpty() && !isNum(v)) {
                String w = v.replaceAll("(?U)\\s", "").replaceFirst(",", ".");
                if (isNum(w)) {
                    f.set(i, new Field(x.tag(), w));
                    mark.accept(x.tag());
                }
            }
            if (FixDictionary.INT.contains(x.tag()) && !v.isEmpty() && !INTEGER.matcher(v).matches() && INTEGER.matcher(v.strip()).matches()) {
                f.set(i, new Field(x.tag(), v.strip()));
                mark.accept(x.tag());
            }
            if (FixDictionary.TIMESTAMP.contains(x.tag())) {
                Matcher t = ISO_TIME.matcher(v);
                if (t.matches()) {
                    f.set(i, new Field(x.tag(), t.group(1) + t.group(2) + t.group(3) + "-" + t.group(4) + ":" + t.group(5) + ":" + t.group(6)
                            + Objects.requireNonNullElse(t.group(7), "")));
                    mark.accept(x.tag());
                }
            }
        }
        if (codes.contains("exectype-old")) {
            set.accept(150, "F");
        }
        if (codes.contains("exectranstype")) {
            drop.accept((x, i) -> x.tag() == 20);
        }
        if (codes.contains("applverid")) {
            drop.accept((x, i) -> x.tag() == 1128);
        }
        if ((codes.contains("qty-sum") || codes.contains("filled-leaves")) && at(f, 38) >= 0 && at(f, 14) >= 0
                && isNum(f.get(at(f, 38)).value()) && isNum(f.get(at(f, 14)).value())) {
            set.accept(151, decSub(f.get(at(f, 38)).value(), f.get(at(f, 14)).value()));
        }
        for (Issue i : m.issues) {
            if (i.code().equals("avgpx")) {
                set.accept(6, jsNum(i.vars().get("want")));
            }
        }
        for (Issue i : m.issues) {
            if (i.code().equals("group")) {
                set.accept((Integer) i.vars().get("tag"), jsNum(i.vars().get("want")));
            }
        }
        int hpos = at(f, 35) + 1;
        List<Integer> missing = new ArrayList<>();
        for (Issue i : m.issues) {
            if (i.code().equals("missing") && !missing.contains(i.tag())) {
                missing.add(i.tag());
            }
        }
        for (int t : missing) {
            if (at(f, t) >= 0) {
                continue;
            }
            Field x = new Field(t, "<" + FixDictionary.NAMES.getOrDefault(t, String.valueOf(t)) + ">");
            if (HEADER.contains(t)) {
                f.add(hpos++, x);
            } else {
                f.add(x);
            }
            mark.accept(t);
        }
        if (codes.contains("seq-low") && at(f, 43) < 0) {
            int i52 = at(f, 52);
            int p = i52 >= 0 ? i52 + 1 : hpos;
            String orig = i52 >= 0 ? f.get(i52).value() : "<OrigSendingTime>";
            f.add(p, new Field(43, "Y"));
            f.add(p + 1, new Field(122, orig));
            mark.accept(43);
            mark.accept(122);
        }
        String line = serialise(f, '|', true);
        List<Field> out = parse(line).getFirst().fields();
        if (!Objects.equals(m.get(9), out.get(at(out, 9)).value())) {
            mark.accept(9);
        }
        if (!Objects.equals(m.get(10), out.get(at(out, 10)).value())) {
            mark.accept(10);
        }
        List<String> extra = new ArrayList<>();
        String begin = Objects.requireNonNullElse(m.get(8), "FIX.4.4");
        java.util.function.BiFunction<String, List<Field>, String> reply = (type, body) -> {
            List<Field> r = new ArrayList<>(List.of(new Field(8, begin), new Field(9, "0"), new Field(35, type),
                    new Field(49, Objects.requireNonNullElse(m.get(56), "<SenderCompID>")),
                    new Field(56, Objects.requireNonNullElse(m.get(49), "<TargetCompID>")), new Field(34, "<MsgSeqNum>"),
                    new Field(52, Objects.requireNonNullElse(m.get(52), "<SendingTime>"))));
            r.addAll(body);
            return serialise(r, '|', true);
        };
        for (Issue i : m.issues) {
            if (i.code().equals("seq-gap")) {
                extra.add(reply.apply("2", List.of(new Field(7, jsNum(i.vars().get("want"))), new Field(16, "0"))));
            }
        }
        for (Issue i : m.issues) {
            if (i.code().equals("testreq")) {
                Object id = i.vars().get("id");
                extra.add(reply.apply("0", List.of(new Field(112, id == null ? "<TestReqID>" : id.toString()))));
            }
        }
        return new Suggestion(line, out, changed, removed, extra, line.equals(serialise(m.fields, '|', false)));
    }

    // ---------- anonymised copy ----------

    /**
     * Each group of fields gets its own pseudonyms, numbered from 1 in order of appearance, the same value always
     * getting the same pseudonym (ClOrdID and OrigClOrdID share a group, so the order chains stay intact).
     * Passwords become ****. Data lengths, then BodyLength and CheckSum are recomputed. Lines use | as the delimiter.
     */
    public static List<String> anonymise(List<FixMessage> msgs) {
        Map<String, Map<String, String>> maps = new HashMap<>();
        List<String> out = new ArrayList<>();
        for (FixMessage m : msgs) {
            List<Field> f = new ArrayList<>();
            for (Field x : m.fields) {
                if (FixDictionary.SECRET.contains(x.tag())) {
                    f.add(new Field(x.tag(), "****"));
                } else if (!FixDictionary.ANONYMISED.containsKey(x.tag()) || x.value().isEmpty()) {
                    f.add(x);
                } else {
                    String g = FixDictionary.ANONYMISED.get(x.tag());
                    Map<String, String> mp = maps.computeIfAbsent(g, k -> new HashMap<>());
                    String p = mp.computeIfAbsent(x.value(), k -> g + (mp.size() + 1));
                    f.add(new Field(x.tag(), p));
                }
            }
            for (int i = 1; i < f.size(); i++) {
                Integer lenTag = FixDictionary.DATA.get(f.get(i).tag());
                if (lenTag != null && f.get(i - 1).tag() == lenTag) {
                    f.set(i - 1, new Field(lenTag, String.valueOf(f.get(i).value().getBytes(StandardCharsets.UTF_8).length)));
                }
            }
            out.add(serialise(f, '|', true));
        }
        return out;
    }

    /**
     * Prints the problems of a log file, then writes its anonymised copy next to it. Options: --dict file.xml (a QuickFIX
     * dictionary to check against), --mifid (MiFID II order record keeping checks).
     */
    public static void main(String[] args) throws Exception {
        FixDict dict = null;
        boolean mifid = false;
        String file = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--dict") && i + 1 < args.length) {
                dict = FixDict.parse(Files.readString(Path.of(args[++i])));
                if (dict == null) {
                    System.err.println("Not a QuickFIX dictionary: " + args[i]);
                    return;
                }
            } else if (args[i].equals("--mifid")) {
                mifid = true;
            } else {
                file = args[i];
            }
        }
        String text = file != null ? Files.readString(Path.of(file))
                : "8=FIX.4.4|9=65|35=A|49=SERVER|56=CLIENT|34=177|52=20090107-18:15:16|98=0|108=30|10=062|\n"
                + "8=FIX.4.4|9=112|35=D|49=CLIENT|56=SERVER|34=2|52=20090107-18:15:17|11=ORD1|55=AIR.PA|54=1|38=100|40=2|60=20090107-18:15:17|10=000|";
        if (dict != null) {
            System.out.println("Dictionary: " + dict.label() + ", " + dict.fieldCount() + " fields, " + dict.messageCount() + " messages");
        }
        FixLog log = analyse(text, new Options(dict, mifid));
        for (FixMessage m : log.messages()) {
            System.out.println("#" + m.n() + " " + m.type() + " " + m.version().label());
            for (Issue i : m.issues()) {
                System.out.println("    " + i.level() + " " + i.code() + " " + i.vars());
            }
        }
        if (file != null) {
            Path out = Path.of(file + ".anonymised");
            Files.write(out, anonymise(log.messages()));
            System.out.println("Anonymised copy: " + out);
        }
    }
}
