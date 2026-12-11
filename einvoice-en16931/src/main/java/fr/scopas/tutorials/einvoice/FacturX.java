package fr.scopas.tutorials.einvoice;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reads a Factur-X (or ZUGFeRD) PDF without a PDF library: finds the invoice XML embedded in it and checks the
 * PDF side (attachment name, AFRelationship, XMP metadata: PDF/A-3 and the Factur-X extension, profile declared
 * in the XMP against the profile of the XML). Check the XML itself with {@link EInvoice#read}.
 *
 * <p>Not a full PDF/A validator (fonts, colours, structure): use veraPDF for that. Handles classic and
 * compressed cross-reference sections and object streams; refuses encrypted PDFs.
 */
public final class FacturX {

    public enum Severity { ERROR, WARNING, INFO }

    /** A finding: code is stable (not-pdf, no-attachment, profile-mismatch...), args fill the message. */
    public record Finding(Severity severity, String code, Map<String, String> args) {
        public String key() {
            return severity + "|" + code;
        }
    }

    /**
     * @param xml          the invoice XML, or null if none was found
     * @param name         its attachment name
     * @param level        conformance level declared in the XMP (fx:ConformanceLevel)
     * @param guideline    specification identifier of the XML (BT-24)
     * @param profile      Factur-X profile of the XML (MINIMUM, BASIC WL, BASIC, EN 16931, EXTENDED, XRECHNUNG)
     * @param attachments  names of every embedded file
     */
    public record Report(byte[] xml, String name, String level, String guideline, String profile, String pdfaPart,
                         String pdfaConformance, String relationship, List<String> attachments, List<Finding> findings) {
        public boolean hasErrors() {
            return findings.stream().anyMatch(f -> f.severity() == Severity.ERROR);
        }
    }

    static final Map<String, String> LEVELS = Map.of(
            "urn:factur-x.eu:1p0:minimum", "MINIMUM",
            "urn:factur-x.eu:1p0:basicwl", "BASIC WL",
            "urn:cen.eu:en16931:2017#compliant#urn:factur-x.eu:1p0:basic", "BASIC",
            "urn:cen.eu:en16931:2017", "EN 16931",
            "urn:cen.eu:en16931:2017#conformant#urn:factur-x.eu:1p0:extended", "EXTENDED");
    private static final Map<String, String> ALIASES = Map.of("EN16931", "EN 16931", "COMFORT", "EN 16931",
            "BASICWL", "BASIC WL", "BASIC-WL", "BASIC WL");
    private static final List<String> LEGACY_NAMES = List.of("zugferd-invoice.xml", "xrechnung.xml", "zugferd-xml.xml");

    private static final Pattern OBJ = Pattern.compile("(\\d+)\\s+(\\d+)\\s+obj\\b");
    private static final Pattern LENGTH = Pattern.compile("/Length\\s+(\\d+)(?:\\s+(\\d+)\\s+R)?");
    private static final Pattern FILTER = Pattern.compile("/Filter\\s*(\\[[^\\]]*\\]|/\\w+)");
    private static final Pattern NAME = Pattern.compile("/\\w+");
    private static final Pattern ENCRYPT = Pattern.compile("/Encrypt\\s*(\\d+\\s+\\d+\\s+R|<<)");
    private static final Pattern EF = Pattern.compile("/EF\\s*<<([\\s\\S]*?)>>");
    private static final Pattern EF_REF = Pattern.compile("/(?:UF|F)\\s+(\\d+)\\s+\\d+\\s+R");
    private static final Pattern REL = Pattern.compile("/AFRelationship\\s*/(\\w+)");
    private static final Pattern ROOT = Pattern.compile("<(?:[\\w.-]+:)?(CrossIndustryInvoice|Invoice|CreditNote)[\\s>/]");
    private static final Pattern GUIDELINE = Pattern.compile(
            "GuidelineSpecifiedDocumentContextParameter[^>]*>\\s*<(?:[\\w.-]+:)?ID[^>]*>\\s*([^<\\s]+)\\s*<");
    private static final Pattern CUSTOMIZATION = Pattern.compile("<(?:[\\w.-]+:)?CustomizationID[^>]*>\\s*([^<\\s]+)\\s*<");

    private FacturX() {
    }

    private static final class Obj {
        final String num;
        final String dict;
        String value;
        int start = -1;
        Integer len;
        String lenRef;
        byte[] data;

        Obj(String num, String dict) {
            this.num = num;
            this.dict = dict;
        }
    }

    public static Report read(byte[] pdf) {
        List<Finding> findings = new ArrayList<>();
        List<String> attachments = new ArrayList<>();
        String text = new String(pdf, StandardCharsets.ISO_8859_1);
        if (!text.substring(0, Math.min(1024, text.length())).contains("%PDF-")) {
            findings.add(new Finding(Severity.ERROR, "not-pdf", Map.of()));
            return new Report(null, null, null, null, null, null, null, null, attachments, findings);
        }
        if (ENCRYPT.matcher(text).find()) {
            findings.add(new Finding(Severity.ERROR, "encrypted", Map.of()));
            return new Report(null, null, null, null, null, null, null, null, attachments, findings);
        }
        List<Obj> list = objects(pdf, text);
        List<Obj> streams = list.stream().filter(o -> o.data != null).toList();
        for (Obj o : streams) {
            if (!o.dict.matches("(?s).*/Type\\s*/ObjStm.*")) {
                continue;
            }
            byte[] d = decode(o);
            if (d == null) {
                continue;
            }
            String t = new String(d, StandardCharsets.ISO_8859_1);
            int first = intOf(o.dict, "/First"), n = intOf(o.dict, "/N");
            String[] head = t.substring(0, Math.min(first, t.length())).trim().split("\\s+");
            for (int i = 0; i < n && 2 * i + 1 < head.length; i++) {
                int s = first + Integer.parseInt(head[2 * i + 1]);
                int e = i + 1 < n ? first + Integer.parseInt(head[2 * i + 3]) : t.length();
                String body = t.substring(s, e).trim();
                if (body.startsWith("<<")) {
                    list.add(new Obj(head[2 * i], body.substring(0, dictEnd(body, 0))));
                }
            }
        }
        Map<String, String> names = new HashMap<>(), rels = new HashMap<>();
        for (Obj o : list) {
            Matcher ef = EF.matcher(o.dict);
            if (!ef.find()) {
                continue;
            }
            Matcher ref = EF_REF.matcher(ef.group(1));
            if (!ref.find()) {
                continue;
            }
            String rest = o.dict.replace(ef.group(), "");
            String name = stringValue(rest, "/UF");
            names.put(ref.group(1), name != null ? name : stringValue(rest, "/F"));
            Matcher rel = REL.matcher(rest);
            rels.put(ref.group(1), rel.find() ? rel.group(1) : null);
        }
        record Invoice(String name, String xml, byte[] bytes, String rel) {
        }
        List<Invoice> invoices = new ArrayList<>();
        boolean unsupported = false;
        int embeddedCount = 0;
        for (Obj o : streams) {
            if (!Pattern.compile("/Type\\s*/EmbeddedFile\\b").matcher(o.dict).find()) {
                continue;
            }
            embeddedCount++;
            String name = names.get(o.num);
            attachments.add(name != null ? name : "?");
            byte[] d = decode(o);
            if (d == null) {
                unsupported = true;
                continue;
            }
            String xml = new String(d, StandardCharsets.UTF_8);
            if (ROOT.matcher(xml).find()) {
                invoices.add(new Invoice(name, xml, d, rels.get(o.num)));
            }
        }
        byte[] xmlBytes = null;
        String name = null, rel = null, guideline = null, profile = null;
        if (invoices.isEmpty()) {
            if (unsupported) {
                findings.add(new Finding(Severity.ERROR, "filter", Map.of()));
            } else if (embeddedCount == 0) {
                findings.add(new Finding(Severity.ERROR, "no-attachment", Map.of()));
            } else {
                findings.add(new Finding(Severity.ERROR, "no-invoice", Map.of("names", String.join(", ", attachments))));
            }
        } else {
            invoices.sort(Comparator.comparingInt(i -> "factur-x.xml".equalsIgnoreCase(i.name()) ? 0 : 1));
            Invoice inv = invoices.getFirst();
            xmlBytes = inv.bytes();
            name = inv.name();
            rel = inv.rel();
            if (invoices.size() > 1) {
                findings.add(new Finding(Severity.WARNING, "several", Map.of("n", String.valueOf(invoices.size()))));
            }
            if (name == null) {
                findings.add(new Finding(Severity.WARNING, "no-name", Map.of()));
            } else if (!name.equalsIgnoreCase("factur-x.xml")) {
                findings.add(new Finding(Severity.WARNING,
                        LEGACY_NAMES.contains(name.toLowerCase(Locale.ROOT)) ? "name-legacy" : "name", Map.of("v", name)));
            }
            if (rel == null) {
                findings.add(new Finding(Severity.WARNING, "no-relationship", Map.of()));
            }
            guideline = guideline(inv.xml());
            profile = levelOf(guideline);
            if (profile == null) {
                findings.add(new Finding(Severity.WARNING, "profile-unknown", Map.of("v", guideline == null ? "" : guideline)));
            } else if (profile.equals("MINIMUM") || profile.equals("BASIC WL")) {
                findings.add(new Finding(Severity.INFO, "profile-minimum", Map.of("v", profile)));
            }
        }
        List<String> xmps = new ArrayList<>();
        for (Obj o : streams) {
            if (Pattern.compile("/Type\\s*/Metadata\\b").matcher(o.dict).find()) {
                byte[] d = decode(o);
                if (d != null) {
                    xmps.add(new String(d, StandardCharsets.UTF_8));
                }
            }
        }
        String xmp = xmps.stream().filter(s -> s.contains("pdfaid:") || s.contains("ConformanceLevel")).findFirst()
                .orElse(xmps.isEmpty() ? null : xmps.getFirst());
        String part = null, conformance = null, level = null;
        if (xmp == null) {
            findings.add(new Finding(Severity.WARNING, "no-xmp", Map.of()));
        } else {
            part = xmpValue(xmp, "part");
            conformance = xmpValue(xmp, "conformance");
            if (!"3".equals(part)) {
                findings.add(new Finding(Severity.WARNING, "not-pdfa3", Map.of("v", part == null ? "" : part)));
            }
            level = xmpValue(xmp, "ConformanceLevel");
            String docName = xmpValue(xmp, "DocumentFileName");
            if (level == null && docName == null) {
                findings.add(new Finding(Severity.WARNING, "no-fx", Map.of()));
            }
            if (docName != null && name != null && !docName.equals(name)) {
                findings.add(new Finding(Severity.WARNING, "xmp-name", Map.of("v", docName, "w", name)));
            }
            if (level != null && profile != null && !normLevel(level).equals(profile)) {
                findings.add(new Finding(Severity.WARNING, "profile-mismatch", Map.of("v", level, "w", profile)));
            }
        }
        return new Report(xmlBytes, name, level, guideline, profile, part, conformance, rel, attachments, findings);
    }

    /** The Factur-X profile for a specification identifier (BT-24), or null if unknown. */
    public static String levelOf(String guideline) {
        if (guideline == null) {
            return null;
        }
        if (LEVELS.containsKey(guideline)) {
            return LEVELS.get(guideline);
        }
        return guideline.toLowerCase(Locale.ROOT).contains("xrechnung") ? "XRECHNUNG" : null;
    }

    static String normLevel(String v) {
        String u = v.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
        return ALIASES.getOrDefault(u.replace(" ", ""), ALIASES.getOrDefault(u, u));
    }

    static String guideline(String xml) {
        Matcher m = GUIDELINE.matcher(xml);
        if (m.find()) {
            return m.group(1);
        }
        m = CUSTOMIZATION.matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    static String xmpValue(String xmp, String name) {
        Matcher m = Pattern.compile("<([\\w.-]+):" + name + ">\\s*([^<]*?)\\s*</").matcher(xmp);
        if (m.find()) {
            return m.group(2);
        }
        m = Pattern.compile("([\\w.-]+):" + name + "\\s*=\\s*\"([^\"]*)\"").matcher(xmp);
        return m.find() ? m.group(2) : null;
    }

    private static int intOf(String dict, String key) {
        Matcher m = Pattern.compile(Pattern.quote(key) + "\\s+(\\d+)").matcher(dict);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static boolean isWs(char c) {
        return c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '\f' || c == '\0';
    }

    private static int skipWs(String t, int i) {
        while (i < t.length() && isWs(t.charAt(i))) {
            i++;
        }
        return i;
    }

    static int dictEnd(String t, int i) {
        int depth = 0;
        while (i < t.length()) {
            char c = t.charAt(i);
            if (c == '(') {
                i = stringEnd(t, i);
                continue;
            }
            if (c == '<' && i + 1 < t.length() && t.charAt(i + 1) == '<') {
                depth++;
                i += 2;
                continue;
            }
            if (c == '>' && i + 1 < t.length() && t.charAt(i + 1) == '>') {
                depth--;
                i += 2;
                if (depth == 0) {
                    return i;
                }
                continue;
            }
            if (c == '<') {
                int j = t.indexOf('>', i);
                i = j < 0 ? t.length() : j + 1;
                continue;
            }
            i++;
        }
        return t.length();
    }

    private static int stringEnd(String t, int i) {
        int depth = 0;
        for (; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '\\') {
                i++;
                continue;
            }
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return i + 1;
                }
            }
        }
        return t.length();
    }

    static String stringValue(String dict, String key) {
        Matcher m = Pattern.compile(Pattern.quote(key) + "\\s*([(<])").matcher(dict);
        while (m.find()) {
            int start = m.end() - 1;
            if (m.group(1).equals("<") && start + 1 < dict.length() && dict.charAt(start + 1) == '<') {
                continue;
            }
            int end = m.group(1).equals("(") ? stringEnd(dict, start) : dict.indexOf('>', start) + 1;
            return pdfString(dict.substring(start, end));
        }
        return null;
    }

    static String pdfString(String tok) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (tok.charAt(0) == '<') {
            String h = tok.substring(1, tok.length() - 1).replaceAll("[^0-9A-Fa-f]", "");
            if (h.length() % 2 == 1) {
                h += "0";
            }
            for (int k = 0; k < h.length(); k += 2) {
                bytes.write(Integer.parseInt(h.substring(k, k + 2), 16));
            }
        } else {
            String s = tok.substring(1, tok.length() - 1);
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c != '\\') {
                    bytes.write(c & 255);
                    continue;
                }
                if (++i >= s.length()) {
                    break;
                }
                char d = s.charAt(i);
                switch (d) {
                    case 'n' -> bytes.write(10);
                    case 'r' -> bytes.write(13);
                    case 't' -> bytes.write(9);
                    case 'b' -> bytes.write(8);
                    case 'f' -> bytes.write(12);
                    case '\n' -> { }
                    case '\r' -> {
                        if (i + 1 < s.length() && s.charAt(i + 1) == '\n') {
                            i++;
                        }
                    }
                    default -> {
                        if (d >= '0' && d <= '7') {
                            StringBuilder o = new StringBuilder().append(d);
                            while (o.length() < 3 && i + 1 < s.length() && s.charAt(i + 1) >= '0' && s.charAt(i + 1) <= '7') {
                                o.append(s.charAt(++i));
                            }
                            bytes.write(Integer.parseInt(o.toString(), 8) & 255);
                        } else {
                            bytes.write(d & 255);
                        }
                    }
                }
            }
        }
        byte[] b = bytes.toByteArray();
        if (b.length >= 2 && (b[0] & 255) == 0xFE && (b[1] & 255) == 0xFF) {
            return new String(b, 2, (b.length - 2) / 2 * 2, StandardCharsets.UTF_16BE);
        }
        return new String(b, StandardCharsets.ISO_8859_1);
    }

    private static List<Obj> objects(byte[] bytes, String text) {
        List<Obj> list = new ArrayList<>();
        Map<String, Obj> byNum = new HashMap<>();
        Matcher m = OBJ.matcher(text);
        int from = 0;
        while (m.find(from)) {
            int p = skipWs(text, m.end());
            from = m.end();
            if (!text.startsWith("<<", p)) {
                int e = text.indexOf("endobj", p);
                Obj o = new Obj(m.group(1), "");
                o.value = text.substring(p, e < 0 ? p : e).trim();
                byNum.put(m.group(1), o);
                continue;
            }
            int de = dictEnd(text, p);
            Obj obj = new Obj(m.group(1), text.substring(p, de));
            int q = skipWs(text, de);
            if (text.startsWith("stream", q)) {
                q += 6;
                if (q < text.length() && text.charAt(q) == '\r') {
                    q++;
                }
                if (q < text.length() && text.charAt(q) == '\n') {
                    q++;
                }
                obj.start = q;
                Matcher len = LENGTH.matcher(obj.dict);
                if (len.find()) {
                    if (len.group(2) == null) {
                        obj.len = Integer.parseInt(len.group(1));
                    } else {
                        obj.lenRef = len.group(1);
                    }
                }
                int stop = text.indexOf("endstream", q);
                from = stop < 0 ? text.length() : stop;
            } else {
                from = de;
            }
            list.add(obj);
            byNum.put(m.group(1), obj);
        }
        for (Obj o : list) {
            if (o.start < 0) {
                continue;
            }
            Integer len = o.len;
            if (len == null && o.lenRef != null && byNum.containsKey(o.lenRef)
                    && byNum.get(o.lenRef).value != null && byNum.get(o.lenRef).value.matches("\\d+")) {
                len = Integer.parseInt(byNum.get(o.lenRef).value);
            }
            int end = -1;
            if (len != null && (long) o.start + len <= bytes.length
                    && text.substring(o.start + len, Math.min(text.length(), o.start + len + 20)).matches("(?s)\\s*endstream.*")) {
                end = o.start + len;
            }
            if (end < 0) {
                end = text.indexOf("endstream", o.start);
                if (end < 0) {
                    end = bytes.length;
                }
                if (end > o.start && text.charAt(end - 1) == '\n') {
                    end--;
                }
                if (end > o.start && text.charAt(end - 1) == '\r') {
                    end--;
                }
            }
            o.data = Arrays.copyOfRange(bytes, o.start, end);
        }
        return list;
    }

    /** Decoded stream bytes, or null when the filter is not supported. */
    private static byte[] decode(Obj o) {
        Matcher f = FILTER.matcher(o.dict);
        if (!f.find()) {
            return o.data;
        }
        List<String> names = NAME.matcher(f.group(1)).results().map(r -> r.group()).toList();
        if (names.size() != 1 || !(names.getFirst().equals("/FlateDecode") || names.getFirst().equals("/Fl"))) {
            return null;
        }
        if (Pattern.compile("/Predictor\\s+([2-9]|1\\d)").matcher(o.dict).find()) {
            return null;
        }
        Inflater inflater = new Inflater();
        inflater.setInput(o.data);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        try {
            while (!inflater.finished()) {
                int n = inflater.inflate(buf);
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    break;
                }
                out.write(buf, 0, n);
            }
        } catch (DataFormatException e) {
            return null;
        } finally {
            inflater.end();
        }
        return out.toByteArray();
    }
}
