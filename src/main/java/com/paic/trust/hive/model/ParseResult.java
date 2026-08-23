package com.paic.trust.hive.model;

import lombok.*;

import java.util.ArrayList;
import java.util.List;

/**
 * The outcome of parsing a single SQL statement: the resolved tables/fields,
 * the operation verb, and any parse error.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParseResult {

    private String sql;

    /** 0-based index of this statement within a multi-statement input. */
    private int statementIndex;

    /** Normalised operation verb (e.g. {@code SELECT}, {@code INSERT}, {@code CREATE}). */
    private String operationType;

    @Builder.Default
    private List<TableFieldGroup> tableFieldGroups = new ArrayList<>();

    /** Non-null when parsing failed; null on success. */
    private String error;

    /** Non-null when parsing succeeded but something noteworthy happened (e.g. multi-statement truncation). */
    private String warning;

    public boolean hasError() {
        return error != null && !error.isEmpty();
    }

    public boolean hasWarning() {
        return warning != null && !warning.isEmpty();
    }

    /** Number of tables resolved (0 on error). */
    public int tableCount() {
        return tableFieldGroups == null ? 0 : tableFieldGroups.size();
    }

    /** Total number of distinct fields across all tables (0 on error). */
    public int fieldCount() {
        if (tableFieldGroups == null) {
            return 0;
        }
        return tableFieldGroups.stream().mapToInt(g -> g.getFields() == null ? 0 : g.getFields().size()).sum();
    }

    /**
     * Pretty, human-readable rendering with emoji markers (for CLI/demo use).
     */
    public String toPrettyString() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== SQL Statement ").append(statementIndex).append(" ===\n");

        if (hasError()) {
            sb.append("❌ Error: ").append(error).append("\n");
            return sb.toString();
        }

        sb.append("📋 Operation: ").append(operationType != null ? operationType : "UNKNOWN").append("\n");
        if (hasWarning()) {
            sb.append("⚠️  Warning: ").append(warning).append("\n");
        }
        String safeSql = sql == null ? "" : sql;
        String displaySql = safeSql.length() > 100 ? safeSql.substring(0, 100) + "..." : safeSql;
        sb.append("📝 SQL: ").append(displaySql).append("\n\n");

        sb.append("📊 Tables and Fields (sorted by execution order):\n");
        sb.append("=".repeat(50)).append("\n");

        if (tableFieldGroups == null || tableFieldGroups.isEmpty()) {
            sb.append("   ⚠️  No tables found\n");
            return sb.toString();
        }

        for (TableFieldGroup group : tableFieldGroups) {
            sb.append("📦 Table: ").append(group.getTableName())
                    .append(group.getTableAlias() != null ? " (alias: " + group.getTableAlias() + ")" : "")
                    .append(group.getOperationType() != null ? " [" + group.getOperationType() + "]" : "")
                    .append(" [Order: ").append(group.getTableOrder()).append("]\n");

            if (group.getFields() == null || group.getFields().isEmpty()) {
                sb.append("   ⚠️  No fields found\n");
            } else {
                for (FieldInfo field : group.getFields()) {
                    sb.append("   🔹 Field: ").append(field.getFieldName())
                            .append(field.getFieldAlias() != null ? " (alias: " + field.getFieldAlias() + ")" : "")
                            .append(" [Type: ").append(field.getFieldType())
                            .append(", Order: ").append(field.getOrder()).append("]");
                    if (field.getExpression() != null) {
                        sb.append("\n       Expression: ").append(field.getExpression());
                    }
                    sb.append("\n");
                }
            }
            sb.append("\n");
        }

        return sb.toString();
    }

    /**
     * Compact one-line summary.
     */
    public String toSimpleString() {
        if (hasError()) {
            return "Statement " + statementIndex + " - Error: " + error;
        }
        return "Statement " + statementIndex + ": " + tableCount() + " tables | " + fieldCount() + " fields";
    }
}
