package fr.scopas.tutorials.doraregister;

import fr.scopas.tutorials.doraregister.Finding.Severity;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Command line: checks a DORA register of information package (zip or unzipped folder) and prints the findings.
 * <pre>./gradlew :dora-register:run --args="path/to/LEI.CON_FR_DORA010100_DORA_2025-12-31_20260315120000000.zip"</pre>
 * Exit code 1 when a blocking problem is found, so it can stop a build or a pipeline.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.err.println("Usage: dora-register <package.zip | unzipped folder>");
            System.exit(2);
        }
        RoiValidator.Report report = RoiValidator.validate(RoiPackage.read(Path.of(args[0])));
        report.rows().forEach((t, n) -> System.out.printf("%-8s %6d rows%n", t, n));
        System.out.println();
        report.findings().stream().limit(1000).forEach(System.out::println);
        if (report.findings().size() > 1000) {
            System.out.println("... " + (report.findings().size() - 1000) + " more");
        }
        System.out.printf("%n%d blocking, %d warnings, %d advice%n", report.count(Severity.BLOCKING),
                report.count(Severity.WARNING), report.count(Severity.ADVICE));
        System.exit(report.acceptable() ? 0 : 1);
    }
}
