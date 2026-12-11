package fr.scopas.tutorials.doraregister;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The DORA register of information as the EBA expects it in a plain-csv package: the 15 templates of
 * Implementing Regulation (EU) 2024/2956, their columns (EBA DPM 4.0 codes), the closed lists of codes,
 * the key columns of each table and the links between tables. Loaded from dora-roi-spec.tsv, the same
 * file the free checker on https://scopas.fr/en/tools/dora-register-of-information-checker/ reads.
 */
public final class RoiSpec {

    /** Column requirement: mandatory, optional, or mandatory under a condition (checked by a rule). */
    public enum Requirement { MANDATORY, OPTIONAL, CONDITIONAL }

    /** A column of a template; type is lei, text, date, int, money, true or list:NAME. */
    public record Column(String table, String code, String itsCode, String type, Requirement requirement,
                         String nameEn, String nameFr) {
        public String list() {
            return type.startsWith("list:") ? type.substring(5) : null;
        }
    }

    /**
     * A template. keys are the key columns, which cannot be empty (EBA check 805); uniqueKeys adds the key
     * columns that may be empty (branch code, recipient of subcontracted services), used for duplicates (806).
     */
    public record Table(String code, List<String> keys, List<String> uniqueKeys, String titleEn, String titleFr,
                        Map<String, Column> columns) {
        /** File name of the table in the package, for example b_01.01.csv. */
        public String fileName() {
            return code.toLowerCase() + ".csv";
        }
    }

    /** A link: every non-empty value of table.column must exist in target.targetColumn. */
    public record ForeignKey(String table, String column, String target, String targetColumn, boolean blocking) {
    }

    private final Map<String, Table> tables;
    private final Map<String, Map<String, String>> lists;
    private final List<ForeignKey> foreignKeys;

    private RoiSpec(Map<String, Table> tables, Map<String, Map<String, String>> lists, List<ForeignKey> fks) {
        this.tables = tables;
        this.lists = lists;
        this.foreignKeys = fks;
    }

    /** The specification shipped with this project. */
    public static RoiSpec load() {
        try (InputStream in = RoiSpec.class.getResourceAsStream("dora-roi-spec.tsv")) {
            if (in == null) {
                throw new IllegalStateException("dora-roi-spec.tsv not found");
            }
            return parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static RoiSpec parse(List<String> lines) {
        Map<String, Table> tables = new LinkedHashMap<>();
        Map<String, Map<String, String>> lists = new HashMap<>();
        List<ForeignKey> fks = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] f = line.split("\t", -1);
            switch (f[0]) {
                case "T" -> {
                    String[] k = f[2].split("\\+", -1);
                    List<String> keys = k[0].isEmpty() ? List.of() : List.of(k[0].split(","));
                    List<String> unique = new ArrayList<>(keys);
                    if (k.length > 1) {
                        unique.addAll(List.of(k[1].split(",")));
                    }
                    tables.put(f[1], new Table(f[1], keys, List.copyOf(unique), f[3], f[4], new LinkedHashMap<>()));
                }
                case "C" -> tables.get(f[1]).columns().put(f[2], new Column(f[1], f[2], f[3], f[4],
                        switch (f[5]) {
                            case "M" -> Requirement.MANDATORY;
                            case "O" -> Requirement.OPTIONAL;
                            default -> Requirement.CONDITIONAL;
                        }, f[6], f[7]));
                case "L" -> lists.computeIfAbsent(f[1], k -> new LinkedHashMap<>()).put(f[2], f[3]);
                case "F" -> fks.add(new ForeignKey(f[1], f[2], f[3], f[4], "E".equals(f[5])));
                default -> throw new IllegalArgumentException("Unknown spec line: " + line);
            }
        }
        return new RoiSpec(Collections.unmodifiableMap(tables), lists, List.copyOf(fks));
    }

    public Map<String, Table> tables() {
        return tables;
    }

    public Table table(String code) {
        return tables.get(code);
    }

    /** Allowed codes of a closed list, with their English labels. */
    public Map<String, String> list(String name) {
        return lists.getOrDefault(name, Map.of());
    }

    public List<ForeignKey> foreignKeys() {
        return foreignKeys;
    }

    /** Template codes, B_01.01 to B_99.01. */
    public Set<String> templateCodes() {
        return new LinkedHashSet<>(tables.keySet());
    }
}
