package fr.scopas.tutorials.doraregister;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The files of a plain-csv reporting package, by path inside the package: META-INF/reportPackage.json,
 * reports/report.json, reports/parameters.csv, reports/FilingIndicators.csv and reports/b_xx.xx.csv.
 * The top folder that the EBA naming puts around them (the package name) is removed.
 */
public final class RoiPackage {

    private final String name;
    private final Map<String, byte[]> files;
    private final boolean zip;

    private RoiPackage(String name, Map<String, byte[]> files, boolean zip) {
        this.name = name;
        this.files = files;
        this.zip = zip;
    }

    /** Reads a .zip package, or a folder holding the unzipped package. */
    public static RoiPackage read(Path path) throws IOException {
        if (Files.isDirectory(path)) {
            Map<String, byte[]> files = new LinkedHashMap<>();
            try (Stream<Path> walk = Files.walk(path)) {
                for (Path p : walk.filter(Files::isRegularFile).sorted().toList()) {
                    files.put(path.relativize(p).toString().replace('\\', '/'), Files.readAllBytes(p));
                }
            }
            return of(path.getFileName().toString(), files, false);
        }
        try (InputStream in = Files.newInputStream(path)) {
            return readZip(path.getFileName().toString(), in);
        }
    }

    /** Reads a zip from a stream; name is the file name as submitted, used by the filename checks. */
    public static RoiPackage readZip(String name, InputStream in) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream zin = new ZipInputStream(in)) {
            for (ZipEntry e; (e = zin.getNextEntry()) != null; ) {
                if (!e.isDirectory()) {
                    files.put(e.getName().replace('\\', '/'), zin.readAllBytes());
                }
            }
        }
        return of(name, files, true);
    }

    public static RoiPackage readZip(String name, byte[] bytes) throws IOException {
        return readZip(name, new ByteArrayInputStream(bytes));
    }

    /** Builds a package from files already in memory (paths with or without the top folder). */
    public static RoiPackage of(String name, Map<String, byte[]> files, boolean zip) {
        return new RoiPackage(name, stripTopFolder(files), zip);
    }

    private static Map<String, byte[]> stripTopFolder(Map<String, byte[]> files) {
        String prefix = null;
        for (String p : files.keySet()) {
            int i = p.indexOf("/reports/");
            int j = p.indexOf("/META-INF/");
            int k = i >= 0 ? i : j;
            if (k >= 0 && !p.startsWith("reports/") && !p.startsWith("META-INF/")) {
                prefix = p.substring(0, k + 1);
                break;
            }
        }
        if (prefix == null) {
            return files;
        }
        Map<String, byte[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            out.put(e.getKey().startsWith(prefix) ? e.getKey().substring(prefix.length()) : e.getKey(), e.getValue());
        }
        return out;
    }

    public String name() {
        return name;
    }

    public boolean isZip() {
        return zip;
    }

    public Map<String, byte[]> files() {
        return files;
    }

    public byte[] file(String path) {
        return files.get(path);
    }
}
