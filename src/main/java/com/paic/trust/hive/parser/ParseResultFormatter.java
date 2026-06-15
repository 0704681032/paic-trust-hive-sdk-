package com.paic.trust.hive.parser;

import java.util.List;

public class ParseResultFormatter {

    /**
     * 创建重复字符的字符串 (Java 8兼容)
     */
    private static String repeat(String str, int times) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < times; i++) {
            sb.append(str);
        }
        return sb.toString();
    }

    /**
     * 详细格式化输出
     */
    public static String formatDetailed(List<SqlParseResult> results) {
        StringBuilder sb = new StringBuilder();
        sb.append("🔍 Hive SQL Parse Results\n");
        sb.append(repeat("=", 60)).append("\n\n");

        for (SqlParseResult result : results) {
            sb.append(result.toPrettyString());
            sb.append(repeat("-", 60)).append("\n\n");
        }

        return sb.toString();
    }

    /**
     * 摘要格式化输出
     */
    public static String formatSummary(List<SqlParseResult> results) {
        StringBuilder sb = new StringBuilder();
        sb.append("📊 Parse Summary:\n");
        sb.append("Total Statements: ").append(results.size()).append("\n");

        int totalTables = 0;
        int totalFields = 0;
        int errors = 0;

        for (SqlParseResult result : results) {
            if (result.hasError()) {
                errors++;
            } else {
                totalTables += result.getTableFieldGroups().size();
                for (TableFieldGroup group : result.getTableFieldGroups()) {
                    totalFields += group.getFields().size();
                }
            }
        }

        sb.append("Successful: ").append(results.size() - errors).append("\n");
        sb.append("Errors: ").append(errors).append("\n");
        sb.append("Total Tables: ").append(totalTables).append("\n");
        sb.append("Total Fields: ").append(totalFields).append("\n");

        return sb.toString();
    }

    /**
     * 表格格式化输出
     */
    public static String formatTable(List<SqlParseResult> results) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("%-5s %-10s %-8s %-10s %-10s\n",
                "Stmt", "Status", "Tables", "Fields", "Operation"));
        sb.append(repeat("-", 50)).append("\n");

        for (SqlParseResult result : results) {
            String status = result.hasError() ? "ERROR" : "OK";
            int tables = result.hasError() ? 0 : result.getTableFieldGroups().size();
            int fields = 0;
            if (!result.hasError()) {
                for (TableFieldGroup group : result.getTableFieldGroups()) {
                    fields += group.getFields().size();
                }
            }
            String operation = result.getOperationType() != null ? result.getOperationType() : "UNKNOWN";

            sb.append(String.format("%-5d %-10s %-8d %-10d %-10s\n",
                    result.getStatementIndex(), status, tables, fields, operation));
        }

        return sb.toString();
    }
}