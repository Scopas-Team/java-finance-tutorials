package fr.scopas.tutorials.doraregister;

import fr.scopas.tutorials.doraregister.Finding.Severity;
import fr.scopas.tutorials.doraregister.RoiSpec.Column;
import fr.scopas.tutorials.doraregister.RoiSpec.ForeignKey;
import fr.scopas.tutorials.doraregister.RoiSpec.Requirement;
import fr.scopas.tutorials.doraregister.RoiSpec.Table;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks a DORA register of information, as a plain-csv reporting package, before it is sent to the
 * competent authority (the ACPR in France). Three kinds of checks:
 * <ul>
 *   <li>BLOCKING: the EBA technical checks that make the package rejected (codes 101 to 809 of the EBA
 *   "Overview of the RoI reporting technical checks and validation rules", 28 April 2025);</li>
 *   <li>WARNING: the EBA validation rules (v8803, v8816...), the mandatory and conditional fields of
 *   Implementing Regulation (EU) 2024/2956 and the LEI check digits;</li>
 *   <li>ADVICE: consistency checks recommended by SCOPAS (unused contracts or providers, missing assessments).</li>
 * </ul>
 * The same rules run in the browser on https://scopas.fr/en/tools/dora-register-of-information-checker/.
 * A pre-check, not the authority's validation: the EBA checks LEIs against GLEIF, which this code does not.
 */
public final class RoiValidator {

    static final String LEI = "eba_qCO:qx2000";
    static final String EUID = "eba_qCO:qx2002";
    static final String YES = "eba_BT:x28";
    static final String BRANCH = "eba_ZZ:x838";
    static final String SUBSEQUENT = "eba_CO:x3";
    static final String LEGAL_PERSON = "eba_CT:x212";
    private static final Set<String> NON_FINANCIAL = Set.of("eba_CT:x317", "eba_CT:x318");
    private static final Set<String> NOT_SUBSTITUTABLE = Set.of("eba_ZZ:x959", "eba_ZZ:x960");

    private static final Pattern FILE_NAME = Pattern.compile(
            "^(?<subject>[A-Z0-9]{20}\\.(?:CON|IND))_(?<country>[A-Z]{2})_(?<framework>DORA\\d{6})_(?<module>DORA)"
                    + "_(?<date>\\d{4}-\\d{2}-\\d{2})_(?<timestamp>\\d{17})\\.zip$");
    private static final Pattern FILE_CHARS = Pattern.compile("^[A-Za-z0-9._-]+$");
    private static final Pattern LEI_FORMAT = Pattern.compile("^[A-Z0-9]{18}[0-9]{2}$");
    private static final Pattern DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern INTEGER = Pattern.compile("^-?\\d+$");
    private static final Pattern DECIMAL = Pattern.compile("^-?\\d+(\\.\\d+)?$");
    private static final Pattern TABLE_FILE = Pattern.compile("^reports/(b_\\d\\d\\.\\d\\d)\\.csv$");

    private final RoiSpec spec;
    private final LocalDate today;
    private final List<Finding> findings = new ArrayList<>();
    /** Parsed tables: code -> rows (column code -> value, empty values left out). */
    private final Map<String, List<Map<String, String>>> data = new LinkedHashMap<>();
    private LocalDate refPeriod;

    private RoiValidator(RoiSpec spec, LocalDate today) {
        this.spec = spec;
        this.today = today;
    }

    /** Checks a package against the shipped specification, with today's date for the future-date check. */
    public static Report validate(RoiPackage pkg) {
        return validate(pkg, RoiSpec.load(), LocalDate.now());
    }

    public static Report validate(RoiPackage pkg, RoiSpec spec, LocalDate today) {
        RoiValidator v = new RoiValidator(spec, today);
        v.run(pkg);
        Map<String, Integer> order = new HashMap<>();
        int i = 0;
        for (String t : spec.tables().keySet()) {
            order.put(t, ++i);
        }
        v.findings.sort(Comparator.comparing(Finding::severity)
                .thenComparing(f -> f.table() == null ? 0 : order.getOrDefault(f.table(), 99))
                .thenComparingInt(Finding::row)
                .thenComparing(f -> f.column() == null ? "" : f.column())
                .thenComparing(Finding::rule));
        Map<String, Integer> rows = new LinkedHashMap<>();
        v.data.forEach((t, r) -> rows.put(t, r.size()));
        return new Report(List.copyOf(v.findings), rows);
    }

    /** The result: findings sorted by severity, then template and row, and the number of rows per template. */
    public record Report(List<Finding> findings, Map<String, Integer> rows) {
        public long count(Severity s) {
            return findings.stream().filter(f -> f.severity() == s).count();
        }

        /** True when no blocking problem was found. */
        public boolean acceptable() {
            return count(Severity.BLOCKING) == 0;
        }
    }

    // ---------------------------------------------------------------------------------------- package

    private void run(RoiPackage pkg) {
        Matcher name = checkFileName(pkg);
        checkEncoding(pkg);
        for (String required : List.of("reports/report.json", "reports/FilingIndicators.csv", "reports/parameters.csv")) {
            byte[] b = pkg.file(required);
            if (b == null || b.length == 0) {
                add(Severity.BLOCKING, "701", null, 0, null, "Missing or empty file " + required + ".");
            }
        }
        String rp = text(pkg, "META-INF/reportPackage.json");
        if (rp == null) {
            add(Severity.BLOCKING, "reportPackage", null, 0, null,
                    "Missing META-INF/reportPackage.json (xBRL report package declaration).");
        } else if (!rp.contains("https://xbrl.org/report-package/2023")) {
            add(Severity.BLOCKING, "reportPackage", null, 0, null,
                    "META-INF/reportPackage.json does not declare the documentType https://xbrl.org/report-package/2023.");
        }
        String report = text(pkg, "reports/report.json");
        if (report != null) {
            Matcher m = Pattern.compile("\"(https?://www\\.eba\\.europa\\.eu/eu/fr/xbrl/crr/fws/dora/([^/\"]+)/mod/dora\\.json)\"")
                    .matcher(report);
            if (!m.find()) {
                add(Severity.BLOCKING, "505", null, 0, null,
                        "reports/report.json must extend the DORA entry point of the EBA taxonomy (…/fws/dora/<version>/mod/dora.json).");
            } else if (!"4.0".equals(m.group(2))) {
                add(Severity.ADVICE, "505", null, 0, null, "report.json points to taxonomy version " + m.group(2)
                        + "; check that it is the one your authority requires for this campaign (4.0 for the 2025 and 2026 reports).");
            }
        }
        checkParameters(pkg, name);
        Set<String> declared = checkFilingIndicators(pkg);
        Set<String> present = new HashSet<>();
        for (String path : pkg.files().keySet()) {
            if (!path.startsWith("reports/") || !path.endsWith(".csv")
                    || path.equals("reports/parameters.csv") || path.equals("reports/FilingIndicators.csv")) {
                continue;
            }
            Matcher m = TABLE_FILE.matcher(path);
            String code = m.matches() ? m.group(1).toUpperCase() : null;
            if (code == null || spec.table(code) == null) {
                add(Severity.BLOCKING, "720", null, 0, null, "Unknown table file " + path + ": file names are b_01.01.csv to b_99.01.csv.");
                continue;
            }
            present.add(code);
            readTable(spec.table(code), pkg.file(path));
        }
        for (String code : declared) {
            if (!present.contains(code)) {
                add(Severity.BLOCKING, "808", code, 0, null, "Template declared in FilingIndicators.csv but file reports/"
                        + code.toLowerCase() + ".csv is missing: send it with its header row even when it has no data.");
            }
        }
        if (data.values().stream().allMatch(List::isEmpty)) {
            add(Severity.BLOCKING, "724", null, 0, null, "No data row in any template.");
            return;
        }
        checkForeignKeys();
        checkBusinessRules();
        checkConsistency();
    }

    private Matcher checkFileName(RoiPackage pkg) {
        if (!pkg.isZip()) {
            return null;
        }
        String n = pkg.name();
        if (!n.toLowerCase().endsWith(".zip")) {
            add(Severity.BLOCKING, "101", null, 0, null, "The package must be a .zip file.");
        }
        if (!FILE_CHARS.matcher(n).matches()) {
            add(Severity.BLOCKING, "104", null, 0, null, "File name may only contain letters, digits, '-', '_' and '.'.");
        }
        Matcher m = FILE_NAME.matcher(n);
        if (!m.matches()) {
            add(Severity.BLOCKING, "105", null, 0, null, "File name must follow LEI.CON_FR_DORA010100_DORA_yyyy-mm-dd_"
                    + "yyyymmddhhmmssfff.zip (reporting subject, country, framework and module, reference date, creation time).");
            return null;
        }
        LocalDate d = date(m.group("date"));
        if (d == null) {
            add(Severity.BLOCKING, "109", null, 0, null, "Reference date in the file name is not a valid date: " + m.group("date") + ".");
        } else if (d.isAfter(today)) {
            add(Severity.BLOCKING, "111", null, 0, null, "Reference date in the file name is in the future: " + d + ".");
        }
        if (!lei(m.group("subject").substring(0, 20))) {
            add(Severity.WARNING, "VR_LEI", null, 0, null, "The LEI in the file name has wrong check digits: "
                    + m.group("subject").substring(0, 20) + ".");
        }
        return m;
    }

    private void checkEncoding(RoiPackage pkg) {
        for (Map.Entry<String, byte[]> e : pkg.files().entrySet()) {
            String p = e.getKey();
            if (!p.endsWith(".csv") && !p.endsWith(".json")) {
                continue;
            }
            byte[] b = e.getValue();
            try {
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b));
            } catch (CharacterCodingException ex) {
                add(Severity.BLOCKING, "306", tableOf(p), 0, null, p + " is not valid UTF-8 (often a file saved as ANSI or Windows-1252 by Excel).");
            }
            if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) {
                add(Severity.ADVICE, "BOM", tableOf(p), 0, null, p + " starts with a byte order mark (BOM): save it as UTF-8 without BOM to be safe.");
            }
        }
    }

    private void checkParameters(RoiPackage pkg, Matcher name) {
        String t = text(pkg, "reports/parameters.csv");
        if (t == null || t.isEmpty()) {
            return;
        }
        List<List<String>> rows = Csv.parse(t).rows();
        if (rows.isEmpty() || rows.getFirst().size() < 2 || !"name".equals(rows.getFirst().get(0)) || !"value".equals(rows.getFirst().get(1))) {
            add(Severity.BLOCKING, "723", null, 0, null, "The header row of parameters.csv must be: name,value.");
        }
        Map<String, String> p = new HashMap<>();
        for (List<String> r : rows.subList(Math.min(1, rows.size()), rows.size())) {
            if (r.size() >= 2) {
                p.put(r.get(0), r.get(1));
            }
        }
        String entity = p.get("entityID");
        if (entity == null || entity.isEmpty()) {
            add(Severity.BLOCKING, "714", null, 0, null, "parameters.csv has no entityID (rs:<LEI>.CON or rs:<LEI>.IND).");
        } else if (!entity.startsWith("rs:")) {
            add(Severity.BLOCKING, "714", null, 0, null, "entityID must start with rs: (for example rs:<LEI>.CON): " + entity + ".");
        } else if (name != null && !entity.substring(3).equals(name.group("subject"))) {
            add(Severity.BLOCKING, "714", null, 0, null, "entityID " + entity + " does not match the file name (" + name.group("subject") + ").");
        }
        String ref = p.get("refPeriod");
        refPeriod = ref == null ? null : date(ref);
        if (ref == null || ref.isEmpty()) {
            add(Severity.BLOCKING, "320", null, 0, null, "parameters.csv has no refPeriod (reference date, yyyy-mm-dd).");
        } else if (refPeriod == null) {
            add(Severity.BLOCKING, "320", null, 0, null, "refPeriod is not a valid yyyy-mm-dd date: " + ref + ".");
        } else if (name != null && !ref.equals(name.group("date"))) {
            add(Severity.BLOCKING, "320", null, 0, null, "refPeriod " + ref + " differs from the reference date of the file name (" + name.group("date") + ").");
        }
        if (p.get("baseCurrency") == null || !p.get("baseCurrency").matches("^iso4217:[A-Z]{3}$")) {
            add(Severity.ADVICE, "baseCurrency", null, 0, null, "parameters.csv should give baseCurrency as iso4217:EUR (or your reporting currency).");
        }
    }

    private Set<String> checkFilingIndicators(RoiPackage pkg) {
        Set<String> declared = new java.util.LinkedHashSet<>();
        String t = text(pkg, "reports/FilingIndicators.csv");
        if (t == null || t.isEmpty()) {
            return declared;
        }
        List<List<String>> rows = Csv.parse(t).rows();
        if (rows.isEmpty() || rows.getFirst().size() != 2 || !"templateID".equals(rows.getFirst().get(0))
                || !"reported".equals(rows.getFirst().get(1))) {
            add(Severity.BLOCKING, "702", null, 0, null, "The header row of FilingIndicators.csv must be: templateID,reported.");
        }
        for (int i = 1; i < rows.size(); i++) {
            List<String> r = rows.get(i);
            if (r.size() == 1 && r.getFirst().isEmpty()) {
                continue;
            }
            if (r.size() == 1) {
                add(Severity.BLOCKING, "705", null, 0, null, "FilingIndicators.csv line " + (i + 1) + ": the true/false value is missing for " + r.getFirst() + ".");
                continue;
            }
            if (r.size() != 2) {
                add(Severity.BLOCKING, "702", null, 0, null, "FilingIndicators.csv line " + (i + 1) + ": 2 columns expected, " + r.size() + " found.");
                continue;
            }
            String code = r.get(0);
            String v = r.get(1);
            if (spec.table(code) == null) {
                add(Severity.BLOCKING, "510", null, 0, null, "FilingIndicators.csv: unknown template code " + code + ".");
                continue;
            }
            if (!declared.add(code)) {
                add(Severity.BLOCKING, "703", null, 0, null, "FilingIndicators.csv: template " + code + " is declared twice.");
            }
            if (v.isEmpty()) {
                add(Severity.BLOCKING, "705", null, 0, null, "FilingIndicators.csv: the true/false value is missing for " + code + ".");
            } else if (!Set.of("true", "false", "1", "0").contains(v)) {
                add(Severity.BLOCKING, "704", null, 0, null, "FilingIndicators.csv: " + code + " must be true, false, 1 or 0, not " + v + ".");
            } else if (v.equals("false") || v.equals("0")) {
                add(Severity.BLOCKING, "808", null, 0, null, "FilingIndicators.csv: " + code + " must be declared true; send the template empty if it has no data.");
            }
        }
        for (String code : spec.templateCodes()) {
            if (!declared.contains(code)) {
                add(Severity.BLOCKING, "808", null, 0, null, "FilingIndicators.csv does not declare " + code + ": all 15 templates must be declared true.");
            }
        }
        return declared;
    }

    // ------------------------------------------------------------------------------------------ tables

    private void readTable(Table table, byte[] bytes) {
        String code = table.code();
        List<Map<String, String>> rows = new ArrayList<>();
        data.put(code, rows);
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        Csv.Result csv = Csv.parse(text);
        if (csv.unterminatedQuote()) {
            add(Severity.BLOCKING, "809", code, 0, null, "A double quote is opened and never closed: the file cannot be read correctly.");
        }
        if (csv.rows().isEmpty() || csv.rows().getFirst().stream().allMatch(String::isEmpty)) {
            add(Severity.BLOCKING, "809", code, 0, null, "The file has no header row (c0010, c0020…).");
            return;
        }
        boolean free = table.columns().isEmpty(); // B_99.01: columns not checked
        List<String> header = csv.rows().getFirst();
        Set<String> seen = new HashSet<>();
        for (String h : header) {
            if (!free && !table.columns().containsKey(h)) {
                add(Severity.BLOCKING, "801", code, 0, h, "Unknown column code " + h + " for " + code + ".");
            }
            if (!seen.add(h)) {
                add(Severity.BLOCKING, "802", code, 0, h, "Column " + h + " appears twice in the header.");
            }
        }
        Map<String, Integer> keys = new HashMap<>();
        for (int i = 1; i < csv.rows().size(); i++) {
            List<String> raw = csv.rows().get(i);
            int rowNo = i;
            if (raw.size() == 1 && raw.getFirst().isEmpty()) {
                continue; // blank line
            }
            if (raw.size() != header.size()) {
                add(Severity.BLOCKING, "809", code, rowNo, null, header.size() + " values expected, " + raw.size()
                        + " found (a comma inside a value must be in double quotes).");
                rows.add(Map.of());
                continue;
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (int c = 0; c < header.size(); c++) {
                if (!raw.get(c).isEmpty()) {
                    row.put(header.get(c), raw.get(c));
                }
            }
            rows.add(row);
            if (free) {
                continue;
            }
            StringBuilder key = new StringBuilder();
            boolean keyMissing = false;
            for (String k : table.keys()) {
                String v = row.get(k);
                if (v == null) {
                    keyMissing = true;
                    add(Severity.BLOCKING, "805", code, rowNo, k, "Key column " + k + " (" + table.columns().get(k).nameEn() + ") is empty.");
                }
            }
            for (String k : table.uniqueKeys()) {
                key.append(row.getOrDefault(k, "")).append('\u0001');
            }
            if (!keyMissing) {
                Integer first = keys.putIfAbsent(key.toString(), rowNo);
                if (first != null) {
                    add(Severity.BLOCKING, "806", code, rowNo, null, "Same key as row " + first + " (" + String.join(", ", table.uniqueKeys()) + ").");
                }
            }
            for (Column col : table.columns().values()) {
                String v = row.get(col.code());
                if (v == null) {
                    if (col.requirement() == Requirement.MANDATORY && !table.keys().contains(col.code())) {
                        add(Severity.WARNING, "mandatory", code, rowNo, col.code(), col.nameEn() + " is mandatory (" + col.itsCode() + ").");
                    }
                    continue;
                }
                checkValue(code, rowNo, col, v);
            }
        }
    }

    private void checkValue(String table, int row, Column col, String v) {
        switch (col.type()) {
            case "date" -> {
                if (!DATE.matcher(v).matches() || date(v) == null) {
                    add(Severity.BLOCKING, "330", table, row, col.code(), col.nameEn() + ": date must be yyyy-mm-dd, not " + v + ".");
                }
            }
            case "int" -> {
                if (!INTEGER.matcher(v).matches()) {
                    add(Severity.BLOCKING, "331", table, row, col.code(), col.nameEn() + ": a whole number is expected, not " + v + ".");
                } else if (v.startsWith("-")) {
                    add(Severity.WARNING, "natural", table, row, col.code(), col.nameEn() + " cannot be negative.");
                }
            }
            case "money" -> {
                if (!DECIMAL.matcher(v).matches()) {
                    add(Severity.BLOCKING, "305", table, row, col.code(), col.nameEn() + ": a number with a dot as decimal separator and no thousands separator is expected, not " + v + ".");
                }
            }
            case "true" -> {
                if (!v.equals("true") && !v.equals("1")) {
                    add(Severity.BLOCKING, "333", table, row, col.code(), "This column must contain true.");
                }
            }
            case "lei" -> checkLei(table, row, col.code(), col.nameEn(), v);
            case "text" -> {
            }
            default -> {
                String list = col.list();
                if (list != null && !spec.list(list).containsKey(v)) {
                    add(Severity.BLOCKING, "503", table, row, col.code(), col.nameEn() + ": " + v + " is not an allowed code"
                            + hint(list, v) + ".");
                }
            }
        }
    }

    /** Suggests the coded form when a plain value was reported, for example FR instead of eba_GA:FR. */
    private String hint(String list, String v) {
        for (String code : spec.list(list).keySet()) {
            if (code.endsWith(":" + v) || spec.list(list).get(code).equalsIgnoreCase(v)) {
                return " (use " + code + ")";
            }
        }
        return switch (list) {
            case "COUNTRY" -> " (countries are written eba_GA:FR)";
            case "CURRENCY" -> " (currencies are written eba_CU:EUR)";
            default -> "";
        };
    }

    private void checkLei(String table, int row, String column, String name, String v) {
        if (!LEI_FORMAT.matcher(v).matches()) {
            add(Severity.WARNING, "VR_LEI", table, row, column, name + ": " + v + " is not a LEI (18 letters or digits then 2 check digits).");
        } else if (!lei(v)) {
            add(Severity.WARNING, "VR_LEI", table, row, column, name + ": the check digits of LEI " + v + " are wrong (ISO 17442).");
        }
    }

    // -------------------------------------------------------------------------------------- relations

    private void checkForeignKeys() {
        for (ForeignKey fk : spec.foreignKeys()) {
            List<Map<String, String>> rows = data.get(fk.table());
            if (rows == null) {
                continue;
            }
            Set<String> targets = values(fk.target(), fk.targetColumn());
            Table target = spec.table(fk.target());
            for (int i = 0; i < rows.size(); i++) {
                String v = rows.get(i).get(fk.column());
                if (v != null && !targets.contains(v)) {
                    add(fk.blocking() ? Severity.BLOCKING : Severity.WARNING, fk.blocking() ? "807" : "link", fk.table(), i + 1, fk.column(),
                            v + " is not found in " + fk.target() + " " + fk.targetColumn() + " (" + target.titleEn() + ").");
                }
            }
        }
    }

    private void checkBusinessRules() {
        each("B_01.02", (r, i) -> {
            if (r.containsKey("c0110") && !r.containsKey("c0100")) {
                add(Severity.WARNING, "v8803", "B_01.02", i, "c0100", "Currency is mandatory when total assets are reported.");
            }
            if (r.containsKey("c0040") && !NON_FINANCIAL.contains(r.get("c0040")) && !r.containsKey("c0110")) {
                add(Severity.WARNING, "v8804", "B_01.02", i, "c0110", "Total assets are mandatory for a financial entity.");
            }
            negative("v22913", "B_01.02", i, "c0110", r);
            LocalDate in = date(r.get("c0080"));
            LocalDate out = date(r.get("c0090"));
            if (in != null && out != null && out.isBefore(in)) {
                add(Severity.ADVICE, "dates", "B_01.02", i, "c0090", "Date of deletion is before the date of integration in the register.");
            }
        });
        each("B_02.01", (r, i) -> {
            if (SUBSEQUENT.equals(r.get("c0020")) && !r.containsKey("c0030")) {
                add(Severity.WARNING, "v8805", "B_02.01", i, "c0030", "A subsequent or associated arrangement must give the reference of its overarching arrangement.");
            }
            negative("v23716", "B_02.01", i, "c0050", r);
        });
        Set<String> critical = new HashSet<>();
        each("B_06.01", (r, i) -> {
            if (YES.equals(r.get("c0050")) && r.containsKey("c0010")) {
                critical.add(r.get("c0010"));
            }
        });
        each("B_02.02", (r, i) -> {
            LocalDate start = date(r.get("c0070"));
            LocalDate end = date(r.get("c0080"));
            if (start != null && end != null && !end.isAfter(start)) {
                add(Severity.WARNING, "v8816", "B_02.02", i, "c0080", "End date must be after the start date.");
            }
            if (end != null && refPeriod != null && end.isBefore(refPeriod) && !r.containsKey("c0090")) {
                add(Severity.WARNING, "its-termination", "B_02.02", i, "c0090", "The arrangement ended before the reference date: give the reason of termination.");
            }
            if (YES.equals(r.get("c0140")) && !r.containsKey("c0150")) {
                add(Severity.WARNING, "its-storage", "B_02.02", i, "c0150", "Data is stored: give the location of the data at rest.");
            }
            if (critical.contains(r.get("c0050"))) {
                for (String c : List.of("c0100", "c0110", "c0120", "c0130", "c0140", "c0180")) {
                    if (!r.containsKey(c)) {
                        add(Severity.WARNING, "its-cif", "B_02.02", i, c, spec.table("B_02.02").columns().get(c).nameEn()
                                + " is mandatory: the service supports a critical or important function (" + r.get("c0050") + ").");
                    }
                }
                if (YES.equals(r.get("c0140")) && !r.containsKey("c0170")) {
                    add(Severity.WARNING, "its-cif", "B_02.02", i, "c0170", "Sensitiveness of the data stored is mandatory for a critical or important function.");
                }
            }
        });
        each("B_04.01", (r, i) -> {
            if (BRANCH.equals(r.get("c0030")) && !r.containsKey("c0040")) {
                add(Severity.WARNING, "its-branch", "B_04.01", i, "c0040", "The user is a branch: give the identification code of the branch.");
            }
        });
        each("B_05.01", (r, i) -> {
            if (LEGAL_PERSON.equals(r.get("c0070"))) {
                if (r.containsKey("c0020") && !Set.of(LEI, EUID).contains(r.get("c0020"))) {
                    add(Severity.WARNING, "v8817", "B_05.01", i, "c0020", "A legal person must be identified by its LEI or EUID.");
                }
                if (r.containsKey("c0040") && !Set.of(LEI, EUID).contains(r.get("c0040"))) {
                    add(Severity.WARNING, "v8818", "B_05.01", i, "c0040", "The additional code of a legal person must be a LEI or EUID.");
                }
            }
            if (LEI.equals(r.get("c0020")) && r.containsKey("c0010")) {
                if (!LEI_FORMAT.matcher(r.get("c0010")).matches()) {
                    add(Severity.WARNING, "v8821", "B_05.01", i, "c0010", "The type of code is LEI but " + r.get("c0010") + " is not a LEI.");
                } else if (!lei(r.get("c0010"))) {
                    add(Severity.WARNING, "VR_LEI", "B_05.01", i, "c0010", "The check digits of LEI " + r.get("c0010") + " are wrong (ISO 17442).");
                }
            }
            if (LEI.equals(r.get("c0040")) && r.containsKey("c0030")) {
                checkLei("B_05.01", i, "c0030", "Additional identification code", r.get("c0030"));
            }
            if (r.containsKey("c0030") && !r.containsKey("c0040")) {
                add(Severity.WARNING, "its-addcode", "B_05.01", i, "c0040", "An additional code is reported: give its type.");
            }
            if (r.containsKey("c0100") && !r.containsKey("c0090")) {
                add(Severity.WARNING, "its-addcode", "B_05.01", i, "c0090", "Currency is mandatory when the annual expense is reported.");
            }
        });
        each("B_05.02", (r, i) -> {
            String rank = r.get("c0050");
            if (rank == null || !INTEGER.matcher(rank).matches()) {
                return;
            }
            long n = Long.parseLong(rank);
            if (n < 1) {
                add(Severity.WARNING, "its-rank", "B_05.02", i, "c0050", "Rank starts at 1 (direct provider).");
            } else if (n == 1) {
                for (String c : List.of("c0060", "c0070")) {
                    if (r.containsKey(c)) {
                        add(Severity.WARNING, "its-rank", "B_05.02", i, c, "Leave the recipient blank for a rank 1 (direct) provider.");
                    }
                }
            } else {
                for (String c : List.of("c0060", "c0070")) {
                    if (!r.containsKey(c)) {
                        add(Severity.WARNING, "its-rank", "B_05.02", i, c, "A subcontractor (rank " + n + ") must name the recipient of its services.");
                    }
                }
            }
        });
        each("B_07.01", (r, i) -> {
            if (NOT_SUBSTITUTABLE.contains(r.get("c0050")) && !r.containsKey("c0060")) {
                add(Severity.WARNING, "v8825", "B_07.01", i, "c0060", "Give the reason why the provider is not or hardly substitutable.");
            }
        });
        // Type of code consistent with B_05.01 for the same provider ("as reported in B_05.01.0020")
        Map<String, String> type = new HashMap<>();
        each("B_05.01", (r, i) -> {
            if (r.containsKey("c0010") && r.containsKey("c0020")) {
                type.put(r.get("c0010"), r.get("c0020"));
            }
        });
        for (String[] p : new String[][]{{"B_02.02", "c0030", "c0040"}, {"B_03.02", "c0020", "c0030"}, {"B_05.02", "c0030", "c0040"}, {"B_07.01", "c0020", "c0030"}}) {
            each(p[0], (r, i) -> {
                String t = type.get(r.get(p[1]));
                if (t != null && r.containsKey(p[2]) && !t.equals(r.get(p[2]))) {
                    add(Severity.WARNING, "its-codetype", p[0], i, p[2], "Type of code " + r.get(p[2]) + " differs from the one in B_05.01 for provider " + r.get(p[1]) + " (" + t + ").");
                }
            });
        }
    }

    private void checkConsistency() {
        Set<String> used = values("B_02.02", "c0010");
        each("B_02.01", (r, i) -> {
            if (r.containsKey("c0010") && !used.contains(r.get("c0010"))) {
                add(Severity.ADVICE, "unused-contract", "B_02.01", i, "c0010", "Arrangement " + r.get("c0010") + " has no row in B_02.02 (entity, provider, function, service).");
            }
        });
        Set<String> providers = new HashSet<>(values("B_02.02", "c0030"));
        providers.addAll(values("B_05.02", "c0030"));
        providers.addAll(values("B_05.02", "c0060"));
        providers.addAll(values("B_05.01", "c0110"));
        each("B_05.01", (r, i) -> {
            if (r.containsKey("c0010") && !providers.contains(r.get("c0010"))) {
                add(Severity.ADVICE, "unused-provider", "B_05.01", i, "c0010", "Provider " + r.get("c0010") + " is not used by any arrangement or supply chain.");
            }
        });
        Set<String> entities = values("B_01.02", "c0010");
        each("B_01.01", (r, i) -> {
            if (r.containsKey("c0010") && !entities.isEmpty() && !entities.contains(r.get("c0010"))) {
                add(Severity.ADVICE, "scope", "B_01.01", i, "c0010", "The entity maintaining the register is not listed in B_01.02.");
            }
        });
        Set<String> critical = new HashSet<>();
        each("B_06.01", (r, i) -> {
            if (YES.equals(r.get("c0050")) && r.containsKey("c0010")) {
                critical.add(r.get("c0010"));
            }
        });
        Set<String> assessed = new HashSet<>();
        each("B_07.01", (r, i) -> assessed.add(r.get("c0010") + "\u0001" + r.get("c0020") + "\u0001" + r.get("c0040")));
        each("B_02.02", (r, i) -> {
            if (critical.contains(r.get("c0050"))
                    && !assessed.contains(r.get("c0010") + "\u0001" + r.get("c0030") + "\u0001" + r.get("c0060"))) {
                add(Severity.ADVICE, "missing-assessment", "B_02.02", i, null, "This service supports a critical or important function but has no assessment in B_07.01 (same arrangement, provider and service type).");
            }
        });
    }

    // ---------------------------------------------------------------------------------------- helpers

    private interface RowCheck {
        void check(Map<String, String> row, int rowNo);
    }

    private void each(String table, RowCheck check) {
        List<Map<String, String>> rows = data.get(table);
        if (rows != null) {
            for (int i = 0; i < rows.size(); i++) {
                check.check(rows.get(i), i + 1);
            }
        }
    }

    private void negative(String rule, String table, int row, String column, Map<String, String> r) {
        String v = r.get(column);
        if (v != null && DECIMAL.matcher(v).matches() && v.startsWith("-") && !v.matches("^-0+(\\.0+)?$")) {
            add(Severity.WARNING, rule, table, row, column, "The amount cannot be negative.");
        }
    }

    private Set<String> values(String table, String column) {
        Set<String> out = new HashSet<>();
        each(table, (r, i) -> {
            if (r.containsKey(column)) {
                out.add(r.get(column));
            }
        });
        return out;
    }

    private void add(Severity s, String rule, String table, int row, String column, String message) {
        findings.add(new Finding(s, rule, table, row, column, message));
    }

    private static String text(RoiPackage pkg, String path) {
        byte[] b = pkg.file(path);
        if (b == null) {
            return null;
        }
        String t = new String(b, StandardCharsets.UTF_8);
        return t.startsWith("﻿") ? t.substring(1) : t;
    }

    private static String tableOf(String path) {
        Matcher m = TABLE_FILE.matcher(path);
        return m.matches() ? m.group(1).toUpperCase() : null;
    }

    static LocalDate date(String s) {
        if (s == null || !DATE.matcher(s).matches()) {
            return null;
        }
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** ISO 17442 check digits: the 20 characters, letters as 10 to 35, modulo 97 equals 1 (ISO 7064 MOD 97-10). */
    public static boolean lei(String s) {
        if (s == null || !LEI_FORMAT.matcher(s).matches()) {
            return false;
        }
        int mod = 0;
        for (char c : s.toCharArray()) {
            int v = Character.isDigit(c) ? c - '0' : c - 'A' + 10;
            mod = v > 9 ? (mod * 100 + v) % 97 : (mod * 10 + v) % 97;
        }
        return mod == 1;
    }
}
