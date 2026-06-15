package com.paic.trust.hive.formatter;

import com.paic.trust.hive.model.ParseResult;
import com.paic.trust.hive.model.TableFieldGroup;

import java.util.List;

/**
 * Plain-text renderers for {@link ParseResult} lists, suitable for CLI consumption.
 */
public final class ParseResultFormatter {

    private ParseResultFormatter() {
    }

    /** Verbose rendering: one detailed block per statement. */
    public static String formatDetailed(List<ParseResult> results) {
        StringBuilder sb = new StringBuilder();
        sb.append("🔍 Hive SQL Parse Results\n");
        sb.append("=".repeat(60)).append("\n\n");

        for (ParseResult result : results) {
            sb.append(result.toPrettyString());
            sb.append("-".repeat(60)).append("\n\n");
        }

        return sb.toString();
    }

    /** Aggregate counts across all statements. */
    public static String formatSummary(List<ParseResult> results) {
        StringBuilder sb = new StringBuilder();
        sb.append("📊 Parse Summary:\n");
        sb.append("Total Statements: ").append(results.size()).append("\n");

        int totalTables = 0;
        int totalFields = 0;
        int errors = 0;

        for (ParseResult result : results) {
            if (result.hasError()) {
                errors++;
            } else {
                totalTables += result.tableCount();
                totalFields += result.fieldCount();
            }
        }

        sb.append("Successful: ").append(results.size() - errors).append("\n");
        sb.append("Errors: ").append(errors).append("\n");
        sb.append("Total Tables: ").append(totalTables).append("\n");
        sb.append("Total Fields: ").append(totalFields).append("\n");

        return sb.toString();
    }

    /** Fixed-width tabular rendering, one row per statement. */
    public static String formatTable(List<ParseResult> results) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("%-5s %-10s %-8s %-8s %-10s%n",
                "Stmt", "Status", "Tables", "Fields", "Operation"));
        sb.append("-".repeat(50)).append("\n");

        for (ParseResult result : results) {
            String status = result.hasError() ? "ERROR" : "OK";
            int tables = result.hasError() ? 0 : result.tableCount();
            int fields = result.hasError() ? 0 : result.fieldCount();
            String operation = result.getOperationType() != null ? result.getOperationType() : "UNKNOWN";

            sb.append(String.format("%-5d %-10s %-8d %-8d %-10s%n",
                    result.getStatementIndex(), status, tables, fields, operation));
        }

        return sb.toString();
    }

    /** Convenience for a single result. */
    public static String formatDetailed(ParseResult result) {
        return formatDetailed(List.of(result));
    }
}
