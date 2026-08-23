package com.paic.trust.hive.model;

import lombok.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A table (real or resolved from a subquery's base tables) together with the columns
 * referenced from it within one parsed statement.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TableFieldGroup {

    /** Resolved table name (may include schema/db prefix, e.g. {@code db.table}). */
    private String tableName;

    /** Alias given to the table in this statement, if any. */
    private String tableAlias;

    /** How this table participates in the statement (read, written, created, ...). */
    private OperationType operationType;

    /** 1-based position of first occurrence in the FROM clause. */
    private int tableOrder;

    @Builder.Default
    private List<FieldInfo> fields = new ArrayList<>();

    /**
     * Sorts the fields by their execution order, then by name for stable output.
     */
    public void sortFieldsByOrder() {
        if (fields == null) {
            return;
        }
        fields.sort(Comparator
                .comparingInt((FieldInfo f) -> f.getOrder())
                .thenComparing(f -> f.getFieldName() == null ? "" : f.getFieldName()));
    }
}
