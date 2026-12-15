package fr.scopas.tutorials.emir;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A small XML reader, the same algorithm as the browser tool's (public/js/emir-check.js on scopas.fr), so that both
 * report the same parse errors. It keeps element names without their namespace prefix, attributes, text and the
 * line of each start tag. It never resolves a DTD or an external entity (no XXE).
 */
final class Xml {

    /** An element: local name, attributes, children, text and line of its start tag. */
    static final class Element {
        final String name;
        final String raw;
        final Map<String, String> attributes = new LinkedHashMap<>();
        final List<Element> children = new ArrayList<>();
        final StringBuilder text = new StringBuilder();
        final int line;

        Element(String raw, int line) {
            this.raw = raw;
            this.name = local(raw);
            this.line = line;
        }

        String text() {
            return text.toString();
        }
    }

    /** The document element, or the error (and its line) when the text is not well-formed XML. */
    record Result(Element root, String error, int line) { }

    private static final Pattern ATTRIBUTE = Pattern.compile("([^\\s=]+)\\s*=\\s*(\"([^\"]*)\"|'([^']*)')");
    private static final Pattern NAME = Pattern.compile("^([^\\s/>]+)");
    private static final Pattern ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#\\d+|\\w+);");

    private Xml() { }

    static String local(String name) {
        int i = name.indexOf(':');
        return i < 0 ? name : name.substring(i + 1);
    }

    static String unescape(String s) {
        if (s.indexOf('&') < 0) return s;
        Matcher m = ENTITY.matcher(s);
        StringBuilder b = new StringBuilder();
        while (m.find()) {
            String e = m.group(1), r;
            if (e.charAt(0) == '#') {
                try {
                    int c = e.charAt(1) == 'x' ? Integer.parseInt(e.substring(2), 16) : Integer.parseInt(e.substring(1));
                    r = Character.isValidCodePoint(c) ? new String(Character.toChars(c)) : m.group();
                } catch (NumberFormatException x) {
                    r = m.group();
                }
            } else {
                r = switch (e) {
                    case "lt" -> "<";
                    case "gt" -> ">";
                    case "amp" -> "&";
                    case "quot" -> "\"";
                    case "apos" -> "'";
                    default -> m.group();
                };
            }
            m.appendReplacement(b, Matcher.quoteReplacement(r));
        }
        m.appendTail(b);
        return b.toString();
    }

    private static int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++;
        return n;
    }

    static Result parse(String src) {
        final int len = src.length();
        int[] line = {1};
        int[] lastPos = {0};
        java.util.function.IntUnaryOperator lineAt = p -> {
            for (int j = lastPos[0]; j < p; j++) if (src.charAt(j) == '\n') line[0]++;
            lastPos[0] = Math.max(lastPos[0], p);
            return line[0];
        };
        int i = !src.isEmpty() && src.charAt(0) == '\uFEFF' ? 1 : 0;
        Deque<Element> stack = new ArrayDeque<>();
        Element top = null, root = null;
        while (i < len) {
            int lt = src.indexOf('<', i);
            if (lt < 0) lt = len;
            if (lt > i && top != null) top.text.append(unescape(src.substring(i, lt)));
            else if (lt > i && !src.substring(i, lt).isBlank()) return new Result(null, "text-outside", lineAt.applyAsInt(i));
            if (lt >= len) break;
            i = lt;
            if (src.startsWith("<!--", i)) {
                int e = src.indexOf("-->", i + 4);
                if (e < 0) return new Result(null, "comment", lineAt.applyAsInt(i));
                i = e + 3;
                continue;
            }
            if (src.startsWith("<![CDATA[", i)) {
                int e = src.indexOf("]]>", i + 9);
                if (e < 0 || top == null) return new Result(null, "cdata", lineAt.applyAsInt(i));
                top.text.append(src, i + 9, e);
                i = e + 3;
                continue;
            }
            if (src.startsWith("<?", i)) {
                int e = src.indexOf("?>", i + 2);
                if (e < 0) return new Result(null, "pi", lineAt.applyAsInt(i));
                i = e + 2;
                continue;
            }
            if (src.startsWith("<!", i)) {
                int e = src.indexOf('>', i + 2);
                if (e < 0) return new Result(null, "doctype", lineAt.applyAsInt(i));
                i = e + 1;
                continue;
            }
            int gt = src.indexOf('>', i);
            if (gt < 0) return new Result(null, "tag", lineAt.applyAsInt(i));
            String q = src.substring(i, gt);
            while (count(q, '"') % 2 == 1 || (count(q, '\'') % 2 == 1 && count(q, '"') == 0)) {
                gt = src.indexOf('>', gt + 1);
                if (gt < 0) return new Result(null, "tag", lineAt.applyAsInt(i));
                q = src.substring(i, gt);
            }
            if (src.charAt(i + 1) == '/') {
                String name = src.substring(i + 2, gt).strip();
                if (top == null || !top.raw.equals(name)) return new Result(null, "close:" + name, lineAt.applyAsInt(i));
                stack.pop();
                top = stack.peek();
                i = gt + 1;
                continue;
            }
            boolean self = src.charAt(gt - 1) == '/';
            String body = src.substring(i + 1, self ? gt - 1 : gt);
            Matcher nm = NAME.matcher(body);
            if (!nm.find()) return new Result(null, "tag", lineAt.applyAsInt(i));
            Element el = new Element(nm.group(1), lineAt.applyAsInt(i));
            Matcher am = ATTRIBUTE.matcher(body.substring(nm.group(1).length()));
            while (am.find()) {
                if (!am.group(1).matches("^xmlns(:.*)?$")) {
                    el.attributes.put(local(am.group(1)), unescape(am.group(3) != null ? am.group(3) : am.group(4)));
                }
            }
            if (top != null) top.children.add(el);
            else if (root == null) root = el;
            else return new Result(null, "two-roots", lineAt.applyAsInt(i));
            if (!self) {
                stack.push(el);
                top = el;
            }
            i = gt + 1;
        }
        if (!stack.isEmpty()) return new Result(null, "unclosed:" + stack.peek().raw, lineAt.applyAsInt(len));
        if (root == null) return new Result(null, "empty", lineAt.applyAsInt(0));
        return new Result(root, null, 0);
    }

    /** The first element with that local name, depth first, the element itself included. */
    static Element find(Element el, String name) {
        if (el.name.equals(name)) return el;
        for (Element c : el.children) {
            Element f = find(c, name);
            if (f != null) return f;
        }
        return null;
    }
}
