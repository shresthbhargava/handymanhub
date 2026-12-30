package com.handymanhub.pilot.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * A CSV file in memory: RFC 4180 quoting and CRLF line endings. Text that a
 * spreadsheet would run as a formula is prefixed with an apostrophe; numbers,
 * booleans and instants are written as they are, a BigDecimal in plain form
 * (never 1E-7). Null is an empty cell.
 */
public class Csv {

    private static final String FORMULA_STARTS = "=+-@\t\r";

    private final StringBuilder out = new StringBuilder();
    private int rows;

    public Csv(String... header) {
        line((Object[]) header);
    }

    public void row(Object... cells) {
        line(cells);
        rows++;
    }

    /** How many rows, not counting the header. */
    public int rows() {
        return rows;
    }

    @Override
    public String toString() {
        return out.toString();
    }

    private void line(Object[] cells) {
        out.append(Arrays.stream(cells).map(Csv::cell).collect(Collectors.joining(","))).append("\r\n");
    }

    private static String cell(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof BigDecimal decimal) {
            return decimal.toPlainString();
        }
        if (value instanceof Double number) {
            return String.format(Locale.ROOT, "%.6f", number);
        }
        if (value instanceof Number || value instanceof Boolean || value instanceof Instant) {
            return value.toString();
        }
        String text = value.toString();
        if (!text.isEmpty() && FORMULA_STARTS.indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        if (text.chars().anyMatch(c -> c == ',' || c == '"' || c == '\r' || c == '\n')) {
            return '"' + text.replace("\"", "\"\"") + '"';
        }
        return text;
    }
}
