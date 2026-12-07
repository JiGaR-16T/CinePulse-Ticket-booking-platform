package com.cinepulse.admin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * BOM-free UTF-8 RFC 4180 CSV serializer neutralizing spreadsheet formula injection
 * ({@code =}, {@code +}, {@code -}, {@code @} prefixes) while preserving dot-separated decimal values.
 */
final class CsvExportWriter {

    private CsvExportWriter() {
    }

    static byte[] writeCsv(List<String> headers, List<List<String>> rows) {
        StringBuilder sb = new StringBuilder();
        appendRow(sb, headers, false);
        for (List<String> row : rows) {
            appendRow(sb, row, true);
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    static String formatDecimal(BigDecimal value) {
        if (value == null) {
            return "0.00";
        }
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    static String formatText(String raw) {
        return raw == null ? "" : raw;
    }

    private static void appendRow(StringBuilder sb, List<String> cells, boolean neutralizeFormulas) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            String cell = cells.get(i);
            if (cell == null) {
                cell = "";
            } else if (neutralizeFormulas && isFormulaStart(cell)) {
                cell = "'" + cell;
            }
            sb.append(escapeRfc4180(cell));
        }
        sb.append("\r\n");
    }

    private static boolean isFormulaStart(String cell) {
        if (cell.isEmpty()) {
            return false;
        }
        char first = cell.charAt(0);
        return first == '=' || first == '+' || first == '-' || first == '@';
    }

    private static String escapeRfc4180(String cell) {
        boolean needsQuotes = false;
        for (int i = 0; i < cell.length(); i++) {
            char c = cell.charAt(i);
            if (c == ',' || c == '"' || c == '\r' || c == '\n') {
                needsQuotes = true;
                break;
            }
        }
        if (!needsQuotes) {
            return cell;
        }
        StringBuilder quoted = new StringBuilder(cell.length() + 4);
        quoted.append('"');
        for (int i = 0; i < cell.length(); i++) {
            char c = cell.charAt(i);
            if (c == '"') {
                quoted.append("\"\"");
            } else {
                quoted.append(c);
            }
        }
        quoted.append('"');
        return quoted.toString();
    }
}
