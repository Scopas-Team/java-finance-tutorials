package fr.scopas.tutorials.doraregister;

/**
 * One problem found in the register.
 *
 * @param severity BLOCKING for the EBA technical checks (the package is rejected), WARNING for the EBA
 *                 validation rules and the mandatory fields of the ITS, ADVICE for SCOPAS consistency checks
 * @param rule     rule identifier, with the EBA code where there is one (for example 807 or v8816)
 * @param table    template code, or null for the package itself
 * @param row      data row number in the CSV file (1 = first row after the header), or 0
 * @param column   column code (c0010...), or null
 * @param message  explanation in English
 */
public record Finding(Severity severity, String rule, String table, int row, String column, String message) {

    public enum Severity { BLOCKING, WARNING, ADVICE }

    /** One line, for logs and the command line: severity, rule, location, message. */
    @Override
    public String toString() {
        StringBuilder where = new StringBuilder();
        if (table != null) {
            where.append(table);
            if (row > 0) {
                where.append(" row ").append(row);
            }
            if (column != null) {
                where.append(' ').append(column);
            }
        } else {
            where.append("package");
        }
        return severity + " [" + rule + "] " + where + ": " + message;
    }

    /** Stable key used to compare results with the browser version: severity|rule|table|row|column. */
    public String key() {
        return severity + "|" + rule + "|" + (table == null ? "" : table) + "|" + row + "|" + (column == null ? "" : column);
    }
}
