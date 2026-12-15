package fr.scopas.tutorials.emir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import fr.scopas.tutorials.emir.Xml.Element;

/**
 * Checks an EMIR Refit derivative trade report (ISO 20022 auth.030.001.03) the way a trade repository does before
 * accepting it:
 * <ol>
 *   <li>the XML schema, as restricted by ESMA's usage guideline: allowed elements, order, multiplicity, code lists,
 *       patterns, lengths, decimals and dates (error code EMIR-XML-002);</li>
 *   <li>ESMA's validation rules (esma74-362-2683): the fields that are mandatory or not relevant for the action
 *       type and level of each report, then the conditional and content rules (EMIR-VR-...).</li>
 * </ol>
 * The rules are data, in the resource emir-refit-spec.json (the same file as public/data/emir/emir-refit-spec.json
 * on scopas.fr, built from ESMA's workbooks). The code is a line-by-line twin of the browser tool
 * (public/js/emir-check.js), and the tests write cases that node scripts/emir-crosscheck.js runs through both.
 * Not covered, as for the browser tool: the GLEIF status of an LEI (only its check digits), the UPI database, the MIC
 * list beyond XXXX and XOFF, and the rules that compare a report with the earlier reports of the same UTI.
 */
public final class EmirRefitValidator {

    /** One finding. report = 1-based index of the report in the file, 0 for the file itself. */
    public record Issue(int report, String sev, String code, String field, String path, int line, String m,
                        Map<String, String> a, String v) { }

    /** A report of the file, summarised. */
    public record Report(int index, int line, String action, String level, String uti, String cp1, String cp2,
                         String event, String eventDate, String asset, String contract, int errors, int warnings) { }

    /** The result for one file. kind: auth.030, invalid (not XML), margins (auth.108), other or unknown. */
    public record Result(String kind, Integer records, List<Report> reports, List<Issue> issues, boolean truncated) { }

    static final int MAX_ISSUES = 20000;
    static final List<String> SPECIAL_CCY = List.of("XAG", "XAU", "XBA", "XBB", "XBC", "XBD", "XDR", "XEU", "XFU", "XPD", "XPT", "XXX");

    private final Map<String, Object> spec;
    private final List<String> actions;
    private final Map<String, Object> actionOf;
    private final Map<String, Object> fields;
    private final Map<String, Object> kinds;
    private final List<Object> rules;
    private final Map<String, Object> tree;
    private final Map<String, Pattern> patterns = new HashMap<>();

    @SuppressWarnings("unchecked")
    public EmirRefitValidator(String specJson) {
        this.spec = (Map<String, Object>) Json.parse(specJson);
        this.actions = (List<String>) (List<?>) spec.get("actions");
        this.actionOf = (Map<String, Object>) spec.get("actionOf");
        this.fields = (Map<String, Object>) spec.get("fields");
        this.kinds = spec.get("kinds") == null ? Map.of() : (Map<String, Object>) spec.get("kinds");
        this.rules = (List<Object>) spec.get("rules");
        this.tree = (Map<String, Object>) spec.get("tree");
    }

    /** The validator with the rules shipped as a resource. */
    public static EmirRefitValidator withBundledRules() {
        try (InputStream in = EmirRefitValidator.class.getResourceAsStream("emir-refit-spec.json")) {
            return new EmirRefitValidator(new String(Objects.requireNonNull(in).readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------------------------------- helpers

    public static boolean isLei(String s) {
        if (!s.matches("[A-Z0-9]{18}[0-9]{2}")) return false;
        int r = 0;
        for (int i = 0; i < s.length(); i++) {
            int c = s.charAt(i), v = c >= 65 ? c - 55 : c - 48;
            r = (v >= 10 ? r * 100 + v : r * 10 + v) % 97;
        }
        return r == 1;
    }

    public static boolean isIsin(String s) {
        if (!s.matches("[A-Z]{2}[A-Z0-9]{9}[0-9]")) return false;
        StringBuilder d = new StringBuilder();
        for (int i = 0; i < 11; i++) {
            char c = s.charAt(i);
            d.append(c >= 'A' ? String.valueOf(c - 55) : String.valueOf(c));
        }
        int sum = 0;
        boolean dbl = true;
        for (int j = d.length() - 1; j >= 0; j--) {
            int x = d.charAt(j) - '0';
            if (dbl) { x *= 2; if (x > 9) x -= 9; }
            sum += x;
            dbl = !dbl;
        }
        return (10 - sum % 10) % 10 == s.charAt(11) - '0';
    }

    static boolean isCcy(String s) {
        return s.matches("[A-Z]{3}") && !SPECIAL_CCY.contains(s);
    }

    static boolean isDate(String s) {
        Matcher m = Pattern.compile("^(\\d{4})-(\\d{2})-(\\d{2})$").matcher(s);
        if (!m.find()) return false;
        int y = Integer.parseInt(m.group(1)), mo = Integer.parseInt(m.group(2)), d = Integer.parseInt(m.group(3));
        if (mo < 1 || mo > 12 || d < 1) return false;
        boolean leap = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0;
        int[] dim = {31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
        return d <= dim[mo - 1];
    }

    static boolean isTime(String s) {
        Matcher m = Pattern.compile("^(\\d{2}):(\\d{2}):(\\d{2})(\\.\\d+)?Z?$").matcher(s);
        return m.find() && Integer.parseInt(m.group(1)) < 24 && Integer.parseInt(m.group(2)) < 60 && Integer.parseInt(m.group(3)) < 60;
    }

    static boolean isDateTime(String s) {
        Matcher m = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})T(\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?)Z$").matcher(s);
        return m.find() && isDate(m.group(1)) && isTime(m.group(2));
    }

    static boolean isDec(String s) {
        return s.matches("-?\\d+(\\.\\d+)?");
    }

    /** Compares two decimal strings exactly: -1, 0 or 1. */
    static int cmpDec(String a, String b) {
        String[] x = decParts(a), y = decParts(b);
        boolean xn = x[0] != null, yn = y[0] != null;
        if (xn != yn) return xn ? -1 : 1;
        int s = xn ? -1 : 1, c;
        if (x[1].length() != y[1].length()) c = x[1].length() < y[1].length() ? -1 : 1;
        else if (!x[1].equals(y[1])) c = x[1].compareTo(y[1]) < 0 ? -1 : 1;
        else {
            int n = Math.max(x[2].length(), y[2].length());
            String xf = x[2] + "0".repeat(n - x[2].length()), yf = y[2] + "0".repeat(n - y[2].length());
            c = xf.equals(yf) ? 0 : xf.compareTo(yf) < 0 ? -1 : 1;
        }
        return c * s;
    }

    /** [negative marker or null, integer part without leading zeros, fraction without trailing zeros]. */
    private static String[] decParts(String v) {
        String x = v.strip();
        boolean neg = !x.isEmpty() && x.charAt(0) == '-';
        if (neg || (!x.isEmpty() && x.charAt(0) == '+')) x = x.substring(1);
        String[] p = x.split("\\.", -1);
        String ip = p[0].replaceFirst("^0+", ""), fp = p.length > 1 ? p[1].replaceFirst("0+$", "") : "";
        if (ip.isEmpty() && fp.isEmpty()) neg = false;
        return new String[] {neg ? "-" : null, ip, fp};
    }

    static int cmpTime(String a, String b) {
        if (a.length() > 10 && b.length() > 10) {
            a = a.replaceFirst("\\.\\d+", "").replaceFirst("Z", "");
            b = b.replaceFirst("\\.\\d+", "").replaceFirst("Z", "");
        } else {
            a = a.substring(0, Math.min(10, a.length()));
            b = b.substring(0, Math.min(10, b.length()));
        }
        int c = a.compareTo(b);
        return c == 0 ? 0 : c < 0 ? -1 : 1;
    }

    private static String head10(String v) {
        return v.substring(0, Math.min(10, v.length()));
    }

    // ---------------------------------------------------------------------------------------- spec access

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> kids(Map<String, Object> n, String key) {
        Object k = n.get(key);
        return k == null ? List.of() : (List<Map<String, Object>>) k;
    }

    private static int intOf(Map<String, Object> n, String key, int def) {
        Object v = n.get(key);
        return v == null ? def : ((Number) v).intValue();
    }

    private static boolean flag(Map<String, Object> n, String key) {
        return n.get(key) != null;
    }

    private static List<String> fieldNumbers(Map<String, Object> n) {
        Object f = n.get("f");
        if (f == null) return List.of();
        if (f instanceof String s) return List.of(s);
        List<String> out = new ArrayList<>();
        for (Object o : (List<?>) f) out.add((String) o);
        return out;
    }

    @SuppressWarnings("unchecked")
    private String obligation(String field, String level, int actionIndex) {
        Map<String, Object> f = (Map<String, Object>) fields.get(field);
        if (f == null) return null;
        String o = (String) f.get("P".equals(level) ? "position" : "trade");
        return actionIndex >= 0 && actionIndex < o.length() ? String.valueOf(o.charAt(actionIndex)) : null;
    }

    // ---------------------------------------------------------------------------------------- schema

    private interface Missing {
        boolean skip(Map<String, Object> node);
    }

    private interface OnAction {
        void accept(Element action, Map<String, Object> node);
    }

    private static Map<String, String> args(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private static Issue schema(String path, int line, String m, Map<String, String> a) {
        return new Issue(0, "error", "EMIR-XML-002", null, path, line, m, a, null);
    }

    private void checkSchema(Element el, Map<String, Object> node, String path, List<Issue> out,
                             String rptPath, OnAction onAction, Missing skipMissing) {
        if (node.get("t") != null) {
            for (Map<String, Object> at : kids(node, "at")) {
                String name = (String) at.get("g"), v = el.attributes.get(name);
                if (v == null) {
                    if (intOf(at, "n", 1) != 0) out.add(schema(path + "@" + name, el.line, "x-attr-missing", args("name", name)));
                } else {
                    checkValue(v, at, path + "@" + name, el.line, out);
                }
            }
            if (!el.children.isEmpty()) out.add(schema(path, el.line, "x-children", args("name", el.children.get(0).name)));
            checkValue(el.text().strip(), node, path, el.line, out);
            return;
        }
        if (!el.text().isBlank()) out.add(schema(path, el.line, "x-text", args()));
        List<Map<String, Object>> ks = kids(node, "k");
        Map<String, Integer> counts = new HashMap<>();
        int lastIdx = -1;
        boolean choice = flag(node, "c");
        for (Element c : el.children) {
            int idx = -1;
            for (int j = 0; j < ks.size(); j++) if (ks.get(j).get("g").equals(c.name)) { idx = j; break; }
            String p = path + "/" + c.name;
            if (idx < 0) { out.add(schema(p, c.line, "x-unknown", args("name", c.name))); continue; }
            Map<String, Object> kn = ks.get(idx);
            if (flag(kn, "x")) { out.add(schema(p, c.line, "x-excluded", args("name", c.name))); continue; }
            if (!choice && idx < lastIdx) out.add(schema(p, c.line, "x-order", args("name", c.name)));
            lastIdx = Math.max(lastIdx, idx);
            int n = counts.merge(c.name, 1, Integer::sum);
            int max = intOf(kn, "m", 1);
            if (max != 0 && n == max + 1) out.add(schema(p, c.line, "x-max", args("name", c.name, "max", String.valueOf(max))));
            if (onAction != null && path.equals(rptPath)) onAction.accept(c, kn);
            else checkSchema(c, kn, p, out, rptPath, onAction, skipMissing);
        }
        if (choice) {
            long chosen = el.children.stream().filter(c -> ks.stream().anyMatch(k -> k.get("g").equals(c.name) && !flag(k, "x"))).count();
            if (chosen == 0) {
                List<String> opts = ks.stream().filter(k -> !flag(k, "x")).map(k -> (String) k.get("g")).toList();
                out.add(schema(path, el.line, "x-choice-none", args("options", String.join(", ", opts))));
            } else if (chosen > 1 && ks.stream().noneMatch(k -> intOf(k, "m", 1) == 0 || intOf(k, "m", 1) > 1)) {
                out.add(schema(path, el.line, "x-choice-many", args()));
            }
            return;
        }
        for (Map<String, Object> k : ks) {
            if (flag(k, "x") || intOf(k, "n", 1) == 0 || counts.containsKey((String) k.get("g"))) continue;
            if (skipMissing != null && skipMissing.skip(k)) continue;
            out.add(schema(path + "/" + k.get("g"), el.line, "x-missing", args("name", (String) k.get("g"))));
        }
    }

    private void checkValue(String v, Map<String, Object> node, String path, int line, List<Issue> out) {
        Function<String, Map<String, String>> a = m -> args("v", v);
        String t = (String) node.get("t");
        switch (t) {
            case "b" -> { if (!v.equals("true") && !v.equals("false")) out.add(schema(path, line, "x-bool", a.apply(null))); }
            case "D" -> { if (!isDate(v)) out.add(schema(path, line, "x-date", a.apply(null))); }
            case "T" -> { if (!isTime(v)) out.add(schema(path, line, "x-time", a.apply(null))); }
            case "DT" -> { if (!isDateTime(v)) out.add(schema(path, line, "x-datetime", a.apply(null))); }
            case "d" -> {
                if (!isDec(v)) { out.add(schema(path, line, "x-decimal", a.apply(null))); return; }
                String[] digits = v.replaceFirst("^-", "").split("\\.", -1);
                String ip = digits[0].replaceFirst("^0+(?=\\d)", ""), fp = digits.length > 1 ? digits[1] : "";
                int fd = intOf(node, "fd", 0), td = intOf(node, "td", 0);
                if (fp.length() > fd) out.add(schema(path, line, "x-fraction", args("v", v, "fd", String.valueOf(fd))));
                else if (ip.replaceFirst("^0$", "").length() + fp.length() > td) out.add(schema(path, line, "x-digits", args("v", v, "td", String.valueOf(td))));
                if (flag(node, "nn") && v.startsWith("-")) out.add(schema(path, line, "x-negative", a.apply(null)));
            }
            default -> {
                Object len = node.get("len");
                if (len != null) {
                    List<?> l = (List<?>) len;
                    int min = ((Number) l.get(0)).intValue(), max = ((Number) l.get(1)).intValue();
                    if (v.length() < min || v.length() > max) {
                        out.add(schema(path, line, "x-length", args("v", v, "min", String.valueOf(min), "max", String.valueOf(max))));
                        return;
                    }
                }
                String re = (String) node.get("re");
                if (re != null && !patterns.computeIfAbsent(re, r -> Pattern.compile("^(?:" + r + ")$")).matcher(v).find()) {
                    out.add(schema(path, line, "x-pattern", args("v", v, "re", re)));
                    return;
                }
                Object codes = node.get("codes");
                if (codes != null && !((List<?>) codes).contains(v)) {
                    out.add(schema(path, line, "x-code", args("v", v, "codes", String.join(", ", ((List<?>) codes).stream().map(String::valueOf).toList()))));
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------- field values

    private static List<Element> nodesAt(Element el, String path) {
        List<Element> cur = new ArrayList<>(List.of(el));
        if (path.isEmpty()) return cur;
        for (String s : path.split("/")) {
            List<Element> next = new ArrayList<>();
            for (Element c : cur) for (Element k : c.children) if (s.equals("*") || k.name.equals(s)) next.add(k);
            cur = next;
        }
        return cur;
    }

    private static final Pattern CHOICE = Pattern.compile("^(.*)\\{(.*)\\}$");
    private static final Pattern ATTR = Pattern.compile("^(.*)@(\\w+)$");

    private List<String> one(Element el, String p) {
        if (p.equals("@action")) return List.of(String.valueOf(actionOf.getOrDefault(el.name, el.name)));
        Matcher cm = CHOICE.matcher(p);
        if (cm.find()) {
            Map<String, String> map = new HashMap<>();
            for (String kv : cm.group(2).split(",")) { String[] x = kv.split("=", -1); map.put(x[0], x.length > 1 ? x[1] : null); }
            List<String> res = new ArrayList<>();
            for (Element n : nodesAt(el, cm.group(1))) for (Element k : n.children) if (map.containsKey(k.name)) res.add(map.get(k.name));
            return res;
        }
        Matcher am = ATTR.matcher(p);
        if (am.find()) {
            List<String> res = new ArrayList<>();
            for (Element n : nodesAt(el, am.group(1))) { String v = n.attributes.get(am.group(2)); if (v != null && !v.isEmpty()) res.add(v); }
            return res;
        }
        List<String> res = new ArrayList<>();
        for (Element n : nodesAt(el, p)) {
            String v = n.text().strip();
            if (v.isEmpty()) continue;
            res.add(v.equals("true") ? "TRUE" : v.equals("false") ? "FALSE" : v);
        }
        return res;
    }

    private List<String> getValues(Element el, List<?> getter) {
        for (Object o : getter) {
            String g = (String) o;
            List<String> v;
            boolean slash = g.indexOf(" +/+ ") > 0;
            if (g.indexOf(" ++ ") > 0 || slash) {
                String[] parts = g.split(slash ? " \\+/\\+ " : " \\+\\+ ");
                List<String> av = one(el, parts[0]), bv = one(el, parts[1]);
                String a = av.isEmpty() ? null : av.get(0), b = bv.isEmpty() ? null : bv.get(0);
                v = a == null && b == null ? List.of() : List.of(slash ? (a == null ? "" : a) + "/" + (b == null ? "" : b) : (a == null ? "" : a) + (b == null ? "" : b));
            } else {
                v = one(el, g);
            }
            if (!v.isEmpty()) return v;
        }
        return List.of();
    }

    // ---------------------------------------------------------------------------------------- rules

    static boolean checkOne(String check, List<String> vals, Function<String, List<String>> get) {
        int colon = check.indexOf(':');
        String c = colon < 0 ? check : check.substring(0, colon), arg = colon < 0 ? "" : check.substring(colon + 1);
        List<String> list = Arrays.asList(arg.split("\\|", -1));
        Function<String, String> first = f -> { List<String> v = get.apply(f); return v.isEmpty() ? null : v.get(0); };
        switch (c) {
            case "req": return !vals.isEmpty();
            case "blank": return vals.isEmpty();
            case "in": return vals.stream().allMatch(list::contains);
            case "notin": return vals.stream().noneMatch(list::contains);
            case "lei": return vals.stream().allMatch(EmirRefitValidator::isLei);
            case "isin": return vals.stream().allMatch(EmirRefitValidator::isIsin);
            case "ccy": return vals.stream().allMatch(EmirRefitValidator::isCcy);
            case "cfi": return vals.stream().allMatch(v -> v.matches("[A-Z]{6}") && v.charAt(0) != 'X' && v.charAt(1) != 'X');
            case "uti": return vals.stream().allMatch(v -> v.length() <= 52 && v.matches("[A-Za-z0-9:.\\-_]+") && !Pattern.compile("^[:.\\-_]|[:.\\-_]$").matcher(v).find());
            case "utinew", "alnumupper": return vals.stream().allMatch(v -> v.matches("[A-Z0-9]+"));
            case "country": return vals.stream().allMatch(v -> v.matches("[A-Z]{2}"));
            case "ccypair": return vals.stream().allMatch(v -> { Matcher m = Pattern.compile("^([A-Z]{3})/([A-Z]{3})$").matcher(v); return m.find() && isCcy(m.group(1)) && isCcy(m.group(2)); });
            case "year": return vals.stream().allMatch(v -> v.matches("(19|20)\\d{2}"));
            case "int": return vals.stream().allMatch(v -> v.matches("\\d{1,5}") && cmpDec(v, "0") > 0);
            case "nonneg": return vals.stream().allMatch(v -> !isDec(v) || cmpDec(v, "0") >= 0);
            case "range": {
                String[] b = arg.split(":", -1);
                return vals.stream().allMatch(v -> !isDec(v) || (cmpDec(v, b[0]) >= 0 && cmpDec(v, b[1]) <= 0));
            }
            case "maxlen": return vals.stream().allMatch(v -> v.length() <= Integer.parseInt(arg));
            case "gedate": return vals.stream().allMatch(v -> head10(v).compareTo(arg) >= 0);
            case "ge", "le", "lt", "eqdate": {
                String o = first.apply(arg);
                if (o == null) return true;
                return vals.stream().allMatch(v -> {
                    int r = c.equals("eqdate") ? (head10(v).equals(head10(o)) ? 0 : 1) : cmpTime(v, o);
                    return switch (c) { case "ge" -> r >= 0; case "le" -> r <= 0; case "lt" -> r < 0; default -> r == 0; };
                });
            }
            case "ne": { String x = first.apply(arg); return x == null || vals.stream().allMatch(v -> !v.equals(x)); }
            case "diff": return vals.stream().allMatch(v -> list.stream().noneMatch(f -> get.apply(f).contains(v)));
            case "any": return !vals.isEmpty() || list.stream().anyMatch(f -> !get.apply(f).isEmpty());
            case "notboth": return !(!vals.isEmpty() && !get.apply(arg).isEmpty());
            case "prefix": { String p = first.apply(arg); return p == null || vals.stream().allMatch(v -> v.substring(0, Math.min(20, v.length())).equals(p)); }
            case "leiprefix": return vals.stream().allMatch(v -> isLei(v.substring(0, Math.min(20, v.length()))));
            default: return true;
        }
    }

    private static final Pattern COND = Pattern.compile("^([\\d.]+k?)(!?=)(.*)$");

    static boolean condHolds(String when, Function<String, List<String>> get) {
        if (when == null || when.isEmpty()) return true;
        for (String t : when.split(" & ")) {
            boolean neg = t.charAt(0) == '!' && t.indexOf('=') < 0;
            if (neg) { if (!get.apply(t.substring(1)).isEmpty()) return false; continue; }
            Matcher m = COND.matcher(t);
            if (!m.find()) { if (get.apply(t).isEmpty()) return false; continue; }
            List<String> v = get.apply(m.group(1));
            List<String> list = Arrays.asList(m.group(3).split("\\|", -1));
            boolean ok = m.group(2).equals("=") ? v.stream().anyMatch(list::contains) : !v.isEmpty() && v.stream().noneMatch(list::contains);
            if (!ok) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------------------------------- validate

    private static final class Rpt {
        int index;
        Element el;
        Map<String, Object> node;
        int line;
        final List<Issue> issues = new ArrayList<>();
    }

    private static Issue withReport(Issue i, int report) {
        return new Issue(report, i.sev(), i.code(), i.field(), i.path(), i.line(), i.m(), i.a(), i.v());
    }

    @SuppressWarnings("unchecked")
    public Result validate(String xml) {
        List<Issue> issues = new ArrayList<>();
        boolean[] truncated = {false};
        java.util.function.Consumer<Issue> add = i -> { if (issues.size() < MAX_ISSUES) issues.add(i); else truncated[0] = true; };
        Xml.Result px = Xml.parse(xml);
        if (px.error() != null) {
            add.accept(new Issue(0, "error", "EMIR-XML-001", null, null, px.line(), "x-parse", args("what", px.error()), null));
            return new Result("invalid", null, List.of(), issues, truncated[0]);
        }
        Element msg = Xml.find(px.root(), "DerivsTradRpt");
        if (msg == null) {
            String kind = Xml.find(px.root(), "DerivsTradMrgnDataRpt") != null ? "margins"
                    : Xml.find(px.root(), "DerivsTradRptQry") != null || Xml.find(px.root(), "DerivsTradStatRpt") != null ? "other" : "unknown";
            add.accept(new Issue(0, "error", "EMIR-XML-002", null, null, px.root().line, "x-not-auth030-" + kind, args("name", px.root().name), null));
            return new Result(kind, null, List.of(), issues, truncated[0]);
        }
        String rptPath = "DerivsTradRpt/TradData/Rpt";
        List<Rpt> reports = new ArrayList<>();
        List<Issue> schemaOut = new ArrayList<>();
        OnAction onAction = (actionEl, actionNode) -> {
            Rpt r = new Rpt();
            r.index = reports.size() + 1;
            r.el = actionEl;
            r.node = actionNode;
            r.line = actionEl.line;
            reports.add(r);
            if (flag(actionNode, "x")) return;
            List<Issue> out = new ArrayList<>();
            String action = (String) actionOf.get(actionEl.name);
            Element levelEl = actionEl.children.stream().filter(k -> k.name.equals("Lvl")).findFirst().orElse(null);
            String level = levelEl != null && levelEl.text().strip().equals("PSTN") ? "P" : "T";
            int ai = actions.indexOf(action);
            Missing skip = k -> fieldNumbers(k).stream().anyMatch(f -> "M".equals(obligation(f, level, ai)));
            checkSchema(actionEl, actionNode, rptPath + "/" + actionEl.name, out, null, null, skip);
            for (Issue i : out) r.issues.add(withReport(i, r.index));
        };
        checkSchema(msg, tree, "DerivsTradRpt", schemaOut, rptPath, onAction, null);
        for (Issue i : schemaOut) add.accept(i);
        Element hdr = Xml.find(msg, "NbRcrds");
        String nb = hdr == null ? null : hdr.text().strip();

        Map<String, Integer> seen = new HashMap<>();
        List<Report> summaries = new ArrayList<>();
        for (Rpt r : reports) {
            Element el = r.el;
            String action = (String) actionOf.get(el.name);
            Map<String, List<String>> cache = new HashMap<>();
            Function<String, List<String>> get = f -> cache.computeIfAbsent(f, x -> {
                Object fd = fields.get(x);
                Object g = fd != null ? ((Map<String, Object>) fd).get("get") : kinds.get(x);
                return g == null ? List.of() : getValues(el, (List<?>) g);
            });
            List<String> lv = get.apply("2.154");
            String level = !lv.isEmpty() && lv.get(0).equals("PSTN") ? "P" : "T";
            String uti = firstOr(get.apply("2.1")), cp1 = firstOr(get.apply("1.4")), cp2 = firstOr(get.apply("1.9"));
            if (action != null && !flag(r.node, "x")) {
                int ai = actions.indexOf(action);
                for (String f : fields.keySet()) {
                    String o = obligation(f, level, ai);
                    List<String> v = get.apply(f);
                    if ("M".equals(o) && v.isEmpty() && !f.equals("2.151")) r.issues.add(new Issue(r.index, "error", "EMIR-M", f, null, el.line, "f-mandatory", args("action", action), null));
                    if ("-".equals(o) && !v.isEmpty()) r.issues.add(new Issue(r.index, "error", "EMIR-NA", f, null, el.line, "f-not-relevant", args("action", action), v.get(0)));
                }
                for (Object ro : rules) {
                    Map<String, Object> rule = (Map<String, Object>) ro;
                    Object acts = rule.get("actions");
                    if (!"*".equals(acts) && !((List<?>) acts).contains(action)) continue;
                    String rl = (String) rule.get("level");
                    if (rl != null && !rl.isEmpty() && !rl.equals(level)) continue;
                    String field = (String) rule.get("field");
                    if ("-".equals(obligation(field, level, ai))) continue;
                    if (!condHolds((String) rule.get("when"), get)) continue;
                    List<String> vals = get.apply(field);
                    String check = (String) rule.get("check");
                    if (!checkOne(check, vals, get)) {
                        r.issues.add(new Issue(r.index, "error", (String) rule.get("code"), field, null, el.line, "r-" + check.split(":")[0],
                                args("when", (String) rule.get("when"), "check", check, "action", action), vals.isEmpty() ? null : vals.get(0)));
                    }
                }
                if ((action.equals("NEWT") || action.equals("POSC")) && !uti.isEmpty()) {
                    String key = uti + "|" + cp1 + "|" + cp2 + "|" + action;
                    Integer first = seen.get(key);
                    if (first != null) r.issues.add(new Issue(r.index, "warning", "DUP-NEWT", "2.1", null, el.line, "w-dup", args("first", String.valueOf(first)), uti));
                    else seen.put(key, r.index);
                }
                Set<String> missing = new HashSet<>(), once = new HashSet<>();
                for (Issue i : r.issues) if (i.code().equals("EMIR-M")) missing.add(i.field());
                r.issues.removeIf(i -> {
                    if (i.m().equals("r-req") && missing.contains(i.field())) return true;
                    return !once.add(i.code() + "|" + Objects.toString(i.field(), "") + "|" + Objects.toString(i.path(), "") + "|" + i.m());
                });
            }
            r.issues.forEach(add);
            int errors = (int) r.issues.stream().filter(i -> i.sev().equals("error")).count();
            summaries.add(new Report(r.index, r.line, action != null ? action : el.name, level, uti, cp1, cp2,
                    firstOr(get.apply("2.152")), firstOr(get.apply("2.153")), firstOr(get.apply("2.11")), firstOr(get.apply("2.10")),
                    errors, r.issues.size() - errors));
        }
        if (nb != null && nb.matches("\\d+") && Long.parseLong(nb) != reports.size()) {
            add.accept(new Issue(0, "warning", "NB-RCRDS", null, null, hdr.line, "w-count", args("nb", nb, "n", String.valueOf(reports.size())), null));
        }
        return new Result("auth.030", reports.size(), summaries, issues, truncated[0]);
    }

    private static String firstOr(List<String> v) {
        return v.isEmpty() ? "" : v.get(0);
    }

    /** A stable text form of the result, the same as summary() in the browser tool. */
    public static String summary(Result res) {
        List<String> lines = new ArrayList<>();
        for (Issue i : res.issues()) {
            lines.add(i.report() + " " + i.sev() + " " + i.code() + " " + Objects.toString(i.field(), "") + " " + Objects.toString(i.path(), "") + " " + i.m());
        }
        lines.sort(null);
        lines.addFirst("kind " + res.kind() + " records " + res.records());
        return String.join("\n", lines);
    }

    /** Usage: java EmirRefitValidator report.xml [more.xml ...] prints the findings of each file. */
    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            System.err.println("usage: EmirRefitValidator <auth.030 report.xml> [...]");
            System.exit(2);
        }
        EmirRefitValidator v = withBundledRules();
        int errors = 0;
        for (String a : args) {
            Result r = v.validate(Files.readString(Path.of(a)));
            long e = r.issues().stream().filter(i -> i.sev().equals("error")).count();
            errors += (int) e;
            System.out.printf("%s: %s, %s report(s), %d error(s), %d warning(s)%n", a, r.kind(), r.records(), e, r.issues().size() - e);
            for (Issue i : r.issues()) {
                System.out.printf("  %s report %d line %d %s %s%s%s%n", i.sev(), i.report(), i.line(), i.code(),
                        i.field() != null ? "field " + i.field() : i.path(), " " + i.m(), i.v() != null ? " [" + i.v() + "]" : "");
            }
        }
        System.exit(errors > 0 ? 1 : 0);
    }
}
