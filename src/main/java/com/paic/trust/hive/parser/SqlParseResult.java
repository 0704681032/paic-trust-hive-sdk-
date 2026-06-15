package com.paic.trust.hive.parser;

import lombok.*;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SqlParseResult {
    private String sql;
    private int statementIndex;
    @Builder.Default
    private List<TableFieldGroup> tableFieldGroups = new ArrayList<>();
    private String error;
    private String operationType;

    public boolean hasError() {
        return error != null && !error.isEmpty();
    }

    /**
     * 创建重复字符的字符串 (Java 8兼容)
     */
    private String repeat(String str, int times) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < times; i++) {
            sb.append(str);
        }
        return sb.toString();
    }

    /**
     * 美化输出解析结果
     */
    public String toPrettyString() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== SQL Statement ").append(statementIndex).append(" ===\n");

        if (hasError()) {
            sb.append("❌ Error: ").append(error).append("\n");
            return sb.toString();
        }

        sb.append("📋 Operation: ").append(operationType != null ? operationType : "UNKNOWN").append("\n");
        String displaySql = sql.length() > 100 ? sql.substring(0, 100) + "..." : sql;
        sb.append("📝 SQL: ").append(displaySql).append("\n");
        sb.append("\n");

        sb.append("📊 Tables and Fields (sorted by execution order):\n");
        sb.append(repeat("=", 50)).append("\n");

        for (TableFieldGroup group : tableFieldGroups) {
            sb.append("📦 Table: ").append(group.getTableName())
                    .append(group.getTableAlias() != null ? " (alias: " + group.getTableAlias() + ")" : "")
                    .append(" [Order: ").append(group.getTableOrder()).append("]\n");

            if (group.getFields().isEmpty()) {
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
     * 简洁版输出
     */
    public String toSimpleString() {
        if (hasError()) {
            return "Statement " + statementIndex + " - Error: " + error;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Statement ").append(statementIndex).append(": ");
        sb.append(tableFieldGroups.size()).append(" tables | ");
        int totalFields = tableFieldGroups.stream().mapToInt(g -> g.getFields().size()).sum();
        sb.append(totalFields).append(" fields");
        return sb.toString();
    }
}