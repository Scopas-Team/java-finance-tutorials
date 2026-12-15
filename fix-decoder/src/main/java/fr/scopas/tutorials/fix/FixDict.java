package fr.scopas.tutorials.fix;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A counterparty's FIX dictionary in the QuickFIX XML format (FIX44.xml, FIX50SP2.xml or a broker's own). Read with a
 * small reader for this format only (elements and attributes; comments, prolog and DOCTYPE skipped), the same regular
 * expressions as the browser decoder so that both read a file the same way.
 *
 * @param begin    the BeginString (FIX.4.4, FIXT.1.1)
 * @param label    for display: "FIX 4.4", "FIX 5.0 SP2"
 * @param fields   tag to name, type (upper case) and enumerated values (value to description)
 * @param messages MsgType to name, required tags (top level, required components expanded) and allowed tags (any depth)
 * @param header   required header tags
 * @param envelope every header and trailer tag
 * @param groups   NumInGroup tag to the tag that starts each entry
 * @param members  NumInGroup tag to every tag an entry may hold
 */
public record FixDict(String begin, String label, Map<Integer, DictField> fields, Map<String, DictMessage> messages,
        List<Integer> header, Set<Integer> envelope, Map<Integer, Integer> groups, Map<Integer, List<Integer>> members) {

    /** A field: name, type (STRING, PRICE, MULTIPLEVALUESTRING...) and enumerated values. */
    public record DictField(String name, String type, Map<String, String> enums) {
    }

    /** A message: name, required tags in the order of the dictionary, every tag it may hold. */
    public record DictMessage(String name, List<Integer> required, Set<Integer> allowed) {
    }

    /** JavaScript's \s, so that both readers split the same way. */
    private static final String WS = "[\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]";
    private static final Pattern COMMENT = Pattern.compile("<!--[\\s\\S]*?-->");
    private static final Pattern PROLOG = Pattern.compile("<\\?[\\s\\S]*?\\?>");
    private static final Pattern DOCTYPE = Pattern.compile("<!DOCTYPE[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG = Pattern.compile(
            "<(/?)([A-Za-z_][\\w.-]*)((?:" + WS + "+[\\w:.-]+" + WS + "*=" + WS + "*(?:\"[^\"]*\"|'[^']*'))*)" + WS + "*(/?)>");
    private static final Pattern ATTR = Pattern.compile("([\\w:.-]+)" + WS + "*=" + WS + "*(?:\"([^\"]*)\"|'([^']*)')");
    private static final Pattern ENTITY = Pattern.compile("&(lt|gt|quot|apos|amp|#\\d+|#x[0-9a-fA-F]+);");
    private static final Pattern NUMBER = Pattern.compile("\\d{1,9}");
    private static final int MAX_DEPTH = 20;

    /** Number of fields and of messages read. */
    public int fieldCount() {
        return fields.size();
    }

    public int messageCount() {
        return messages.size();
    }

    // ---------- the XML reader ----------

    record Node(String name, Map<String, String> attrs, List<Node> kids) {
        String attr(String n) {
            return attrs.get(n);
        }
    }

    static String unescape(String s) {
        Matcher m = ENTITY.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String e = m.group(1);
            String r = switch (e) {
                case "lt" -> "<";
                case "gt" -> ">";
                case "quot" -> "\"";
                case "apos" -> "'";
                case "amp" -> "&";
                default -> {
                    String digits = e.charAt(1) == 'x' ? e.substring(2) : e.substring(1);
                    int radix = e.charAt(1) == 'x' ? 16 : 10;
                    String d = digits.replaceFirst("^0+(?=.)", "");
                    long c = d.length() > 8 ? Long.MAX_VALUE : Long.parseLong(d, radix);
                    yield c > 0 && c < 0x110000 ? new String(Character.toChars((int) c)) : m.group();
                }
            };
            m.appendReplacement(sb, Matcher.quoteReplacement(r));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    static Node tree(String text) {
        String s = text == null ? "" : text;
        s = COMMENT.matcher(s).replaceAll("");
        s = PROLOG.matcher(s).replaceAll("");
        s = DOCTYPE.matcher(s).replaceAll("");
        Node root = new Node("#", new HashMap<>(), new ArrayList<>());
        List<Node> stack = new ArrayList<>(List.of(root));
        Matcher m = TAG.matcher(s);
        while (m.find()) {
            if (!m.group(1).isEmpty()) {
                for (int i = stack.size() - 1; i > 0; i--) {
                    if (stack.get(i).name().equals(m.group(2))) {
                        stack.subList(i, stack.size()).clear();
                        break;
                    }
                }
                continue;
            }
            Map<String, String> attrs = new HashMap<>();
            Matcher a = ATTR.matcher(m.group(3));
            while (a.find()) {
                attrs.put(a.group(1), unescape(a.group(2) != null ? a.group(2) : a.group(3)));
            }
            Node node = new Node(m.group(2), attrs, new ArrayList<>());
            stack.getLast().kids().add(node);
            if (m.group(4).isEmpty()) {
                stack.add(node);
            }
        }
        return root;
    }

    static Node child(Node node, String name) {
        if (node == null) {
            return null;
        }
        for (Node k : node.kids()) {
            if (k.name().equals(name)) {
                return k;
            }
        }
        return null;
    }

    private static List<Node> kidsOf(Node node) {
        return node == null ? List.of() : node.kids();
    }

    /** JavaScript's parseInt(s, 10), NaN as null. */
    private static Long parseInt(String s) {
        Matcher m = Pattern.compile("^" + WS + "*([+-]?)(\\d+)").matcher(s);
        if (!m.find()) {
            return null;
        }
        long v = m.group(2).length() > 15 ? Long.MAX_VALUE / 4 : Long.parseLong(m.group(2));
        return m.group(1).equals("-") ? -v : v;
    }

    // ---------- the dictionary ----------

    /** Reads a QuickFIX XML dictionary; null when the text is not one (no fix element, or no field and no message). */
    public static FixDict parse(String text) {
        Node fix = child(tree(text), "fix");
        if (fix == null) {
            return null;
        }
        String type = "FIXT".equals(fix.attr("type")) ? "FIXT" : "FIX";
        String major = or(fix.attr("major"), "");
        String minor = or(fix.attr("minor"), "");
        Long sp = parseInt(or(fix.attr("servicepack"), "0"));
        Reader r = new Reader();
        String begin = type.equals("FIXT") ? "FIXT.1.1" : "FIX." + major + "." + minor;
        String label = type + " " + major + "." + minor + (sp != null && sp > 0 ? " SP" + sp : "");
        for (Node f : kidsOf(child(fix, "fields"))) {
            String number = or(f.attr("number"), "");
            if (!f.name().equals("field") || !NUMBER.matcher(number).matches() || or(f.attr("name"), "").isEmpty()) {
                continue;
            }
            Map<String, String> e = new LinkedHashMap<>();
            for (Node v : f.kids()) {
                if (v.name().equals("value") && v.attr("enum") != null) {
                    e.put(v.attr("enum"), or(v.attr("description"), v.attr("enum")));
                }
            }
            int tag = Integer.parseInt(number);
            r.fields.put(tag, new DictField(f.attr("name"), or(f.attr("type"), "").toUpperCase(java.util.Locale.ROOT), e));
            r.byName.put(f.attr("name"), tag);
        }
        for (Node c : kidsOf(child(fix, "components"))) {
            if (c.name().equals("component") && !or(c.attr("name"), "").isEmpty()) {
                r.comps.put(c.attr("name"), c);
            }
        }
        List<Integer> header = new ArrayList<>();
        Set<Integer> envelope = new TreeSet<>();
        Node h = child(fix, "header");
        Node t = child(fix, "trailer");
        if (h != null) {
            header = r.required(h, 0);
            r.all(h, 0, envelope);
        }
        if (t != null) {
            r.all(t, 0, envelope);
        }
        Map<String, DictMessage> messages = new LinkedHashMap<>();
        for (Node m : kidsOf(child(fix, "messages"))) {
            if (!m.name().equals("message") || m.attr("msgtype") == null) {
                continue;
            }
            String mt = m.attr("msgtype");
            messages.put(mt, new DictMessage(or(m.attr("name"), mt), r.required(m, 0), r.all(m, 0, new TreeSet<>())));
        }
        for (Node c : r.comps.values()) {
            r.all(c, 0, new TreeSet<>());
        }
        if (r.fields.isEmpty() && messages.isEmpty()) {
            return null;
        }
        return new FixDict(begin, label, r.fields, messages, header, envelope, r.groups, r.members);
    }

    /** JavaScript's a || b for strings. */
    private static String or(String a, String b) {
        return a != null && !a.isEmpty() ? a : b;
    }

    /** The state of one read: fields by name, components, and the groups found on the way. */
    private static final class Reader {
        final Map<Integer, DictField> fields = new LinkedHashMap<>();
        final Map<String, Integer> byName = new HashMap<>();
        final Map<String, Node> comps = new LinkedHashMap<>();
        final Map<Integer, Integer> groups = new LinkedHashMap<>();
        final Map<Integer, List<Integer>> members = new LinkedHashMap<>();

        Integer tagOf(Node n) {
            // the browser looks up "undefined" when the name is missing
            return byName.get(n.attr("name") == null ? "undefined" : n.attr("name"));
        }

        /** Required tags at the top level of a block: required fields and groups, required components expanded. */
        List<Integer> required(Node node, int depth) {
            List<Integer> out = new ArrayList<>();
            if (depth > MAX_DEPTH) {
                return out;
            }
            for (Node k : node.kids()) {
                if (!"Y".equals(k.attr("required"))) {
                    continue;
                }
                if (k.name().equals("component")) {
                    Node c = comps.get(k.attr("name"));
                    if (c != null) {
                        out.addAll(required(c, depth + 1));
                    }
                    continue;
                }
                Integer t = tagOf(k);
                if ((k.name().equals("field") || k.name().equals("group")) && t != null && !out.contains(t)) {
                    out.add(t);
                }
            }
            return out;
        }

        /** Every tag a block may hold, at any depth; records each group's first member and members on the way. */
        Set<Integer> all(Node node, int depth, Set<Integer> into) {
            if (depth > MAX_DEPTH) {
                return into;
            }
            for (Node k : node.kids()) {
                if (k.name().equals("component")) {
                    Node c = comps.get(k.attr("name"));
                    if (c != null) {
                        all(c, depth + 1, into);
                    }
                    continue;
                }
                Integer t = tagOf(k);
                if (t == null || (!k.name().equals("field") && !k.name().equals("group"))) {
                    continue;
                }
                into.add(t);
                if (k.name().equals("group")) {
                    Set<Integer> inner = all(k, depth + 1, new TreeSet<>());
                    Integer first = firstTag(k, depth + 1);
                    if (first != null && !groups.containsKey(t)) {
                        groups.put(t, first);
                    }
                    List<Integer> m = new ArrayList<>(inner);
                    for (int x : members.getOrDefault(t, List.of())) {
                        if (!m.contains(x)) {
                            m.add(x);
                        }
                    }
                    members.put(t, m);
                    into.addAll(inner);
                }
            }
            return into;
        }

        Integer firstTag(Node node, int depth) {
            if (depth > MAX_DEPTH) {
                return null;
            }
            for (Node k : node.kids()) {
                if (k.name().equals("component")) {
                    Node c = comps.get(k.attr("name"));
                    if (c != null) {
                        Integer t = firstTag(c, depth + 1);
                        if (t != null) {
                            return t;
                        }
                    }
                    continue;
                }
                if (k.name().equals("field") || k.name().equals("group")) {
                    return tagOf(k);
                }
            }
            return null;
        }
    }
}
