package com.paic.trust.hive.model;

import lombok.*;

/**
 * A single column referenced by a parsed SQL statement, scoped to its owning table.
 *
 * <p>The {@code order} field preserves the column's first-occurrence position within
 * the parsed statement, so consumers can reconstruct a stable, execution-like ordering.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FieldInfo {

    /** Fully-resolved column name as Druid reported it (without table prefix). */
    private String fieldName;

    /** Alias if the column was explicitly aliased (e.g. {@code AVG(salary) AS avg_sal}), else null. */
    private String fieldAlias;

    /** Where in the statement this column was referenced. */
    private FieldType fieldType;

    /**
     * 1-based sequence reflecting the column's first-occurrence position among this
     * table's fields within the statement (0 if unknown).
     */
    private int order;

    /** Full textual expression for computed columns (e.g. {@code AVG(salary) * 1.1}), else null. */
    private String expression;

    /**
     * SQL clause in which a column was referenced.
     *
     * <p>Note: {@link #ORDER_BY_FIELD} is currently reserved — Druid's
     * {@code SchemaStatVisitor} does not attribute order-by columns to tables.
     */
    public enum FieldType {
        SELECT_FIELD,
        WHERE_FIELD,
        JOIN_FIELD,
        GROUP_BY_FIELD,
        ORDER_BY_FIELD,
        HAVING_FIELD
    }
}
