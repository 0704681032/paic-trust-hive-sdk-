package com.paic.trust.hive;

import com.alibaba.druid.DbType;
import com.alibaba.druid.sql.SQLUtils;
import com.alibaba.druid.sql.ast.SQLStatement;
import com.alibaba.druid.sql.ast.statement.*;
import com.alibaba.druid.sql.visitor.SchemaStatVisitor;
import com.alibaba.druid.stat.TableStat;
import com.paic.trust.hive.model.*;
import lombok.extern.slf4j.Slf4j;

import java.util.*;

/**
 * Single entry point for parsing Hive SQL and extracting the referenced tables/columns.
 *
 * <p>Built on top of Druid's {@link SchemaStatVisitor}, so column-to-table attribution
 * and per-table operation modes (read/write/create/...) come directly from Druid rather
 * than fragile hand-written AST traversal. Statement splitting uses Druid's own parser,
 * which correctly handles {@code ;} inside string literals and comments.
 *
 * <p>Instances are stateless and therefore thread-safe; a single instance may be shared.
 *
 * <pre>
 *   HiveSqlParser parser = HiveSqlParser.forHive();
 *   ParseResult r   = parser.parse("SELECT a FROM t WHERE b &gt; 1");
 *   List&lt;ParseResult&gt; rs = parser.parseAll("SELECT 1; SELECT 2");
 * </pre>
 */
@Slf4j
public final class HiveSqlParser {

    private final DbType dialect;

    private HiveSqlParser(DbType dialect) {
        this.dialect = Objects.requireNonNull(dialect, "dialect");
    }

    /** Creates a parser configured for the Hive dialect. */
    public static HiveSqlParser forHive() {
        return new HiveSqlParser(DbType.hive);
    }

    /**
     * Creates a parser for an explicit Druid {@link DbType}, e.g. for cross-dialect use
     * ({@code DbType.mysql}, {@code DbType.odps}, ...). Prefer {@link #forHive()} normally.
     */
    public static HiveSqlParser of(DbType dialect) {
        return new HiveSqlParser(dialect);
    }

    /**
     * Parses a possibly multi-statement SQL string and returns one result per statement.
     *
     * <p>Statement boundaries are determined by Druid's parser, so a {@code ;} that
     * appears inside a string literal or comment does NOT split the input. If the input
     * cannot be parsed at all, a single result carrying the parse error is returned
     * (this method never throws and never returns {@code null}).
     */
    public List<ParseResult> parseAll(String sql) {
        if (sql == null || sql.trim().isEmpty()) {
            return Collections.emptyList();
        }

        List<SQLStatement> statements;
        try {
            statements = SQLUtils.parseStatements(sql, dialect);
        } catch (Exception e) {
            log.warn("Failed to parse SQL: {}", e.getMessage());
            return List.of(errorResult(sql, 0, e));
        }
        if (statements == null || statements.isEmpty()) {
            return Collections.emptyList();
        }

        List<ParseResult> results = new ArrayList<>(statements.size());
        for (int i = 0; i < statements.size(); i++) {
            results.add(parseStatement(statements.get(i), i));
        }
        return results;
    }

    /**
     * Parses a single SQL statement. If the input contains multiple statements, only
     * the first is parsed and the rest are noted in the result's warning (the result
     * is not flagged as an error). Use {@link #parseAll(String)} for multi-statement input.
     */
    public ParseResult parse(String sql) {
        if (sql == null || sql.trim().isEmpty()) {
            return ParseResult.builder().sql(sql).error("SQL is null or empty").build();
        }

        List<SQLStatement> statements;
        try {
            statements = SQLUtils.parseStatements(sql, dialect);
        } catch (Exception e) {
            log.warn("Failed to parse SQL: {}", e.getMessage());
            return errorResult(sql, 0, e);
        }
        if (statements == null || statements.isEmpty()) {
            return ParseResult.builder().sql(sql).error("No parseable SQL statement found").build();
        }

        ParseResult first = parseStatement(statements.get(0), 0);
        first.setSql(sql);
        if (statements.size() > 1) {
            first.setWarning("Input contained " + statements.size()
                    + " statements; only the first was parsed. Use parseAll() for multi-statement input.");
        }
        return first;
    }

    /** Builds an error result for input that could not be parsed at all. */
    private static ParseResult errorResult(String sql, int index, Exception cause) {
        String message = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
        return ParseResult.builder()
                .sql(sql)
                .statementIndex(index)
                .error("Parse error: " + message)
                .tableFieldGroups(new ArrayList<>())
                .build();
    }

    private ParseResult parseStatement(SQLStatement stmt, int index) {
        ParseResult.ParseResultBuilder b = ParseResult.builder().statementIndex(index);

        try {
            SchemaStatVisitor visitor = SQLUtils.createSchemaStatVisitor(dialect);
            stmt.accept(visitor);

            b.operationType(detectOperationVerb(stmt));

            // Look up per-table TableStat (operation counters) once. LinkedHashMap keeps
            // the tableOrder assignment below deterministic across runs.
            Map<String, TableStat> tableStats = new LinkedHashMap<>();
            for (Map.Entry<TableStat.Name, TableStat> e : visitor.getTables().entrySet()) {
                tableStats.put(e.getKey().getName(), e.getValue());
            }

            // Group columns by owning table, preserving first-occurrence order.
            Map<String, TableFieldGroup> groups = new LinkedHashMap<>();
            Map<String, Integer> fieldSeq = new HashMap<>();
            int[] tableCounter = {0};
            int[] fieldCounter = {0};

            for (TableStat.Column column : visitor.getColumns()) {
                String table = normalizeTable(column.getTable());
                TableFieldGroup group = groups.computeIfAbsent(table, k -> TableFieldGroup.builder()
                        .tableName(k)
                        .operationType(tableOperationType(tableStats.get(k)))
                        .tableOrder(++tableCounter[0])
                        .fields(new ArrayList<>())
                        .build());

                String fieldName = normalizeColumn(column.getName());
                // Druid reports each distinct column once; assign a stable 1-based
                // sequence on first sight so fields keep their textual order.
                int order = fieldSeq.computeIfAbsent(table + '.' + fieldName, k -> ++fieldCounter[0]);
                group.getFields().add(FieldInfo.builder()
                        .fieldName(fieldName)
                        .fieldType(fieldTypeOf(column))
                        .order(order)
                        .build());
            }

            // Tables referenced with no column info (e.g. CREATE/DROP TABLE) still get reported.
            for (Map.Entry<String, TableStat> e : tableStats.entrySet()) {
                groups.computeIfAbsent(e.getKey(), k -> TableFieldGroup.builder()
                        .tableName(k)
                        .operationType(tableOperationType(e.getValue()))
                        .tableOrder(++tableCounter[0])
                        .fields(new ArrayList<>())
                        .build());
            }

            // Druid counts TRUNCATE as a delete-style mode; surface it as DROP to stay
            // consistent with OperationType.fromVerb and the documented semantics.
            if (stmt instanceof SQLTruncateStatement) {
                groups.values().forEach(g -> g.setOperationType(OperationType.DROP));
            }

            for (TableFieldGroup g : groups.values()) {
                g.sortFieldsByOrder();
            }

            b.tableFieldGroups(new ArrayList<>(groups.values()));
        } catch (Exception e) {
            log.warn("Failed to analyse statement {}: {}", index, e.getMessage());
            b.error("Analysis error: " + e.getMessage());
        }

        ParseResult result = b.build();
        result.setSql(stmt.toString());
        return result;
    }

    /** Maps a parsed statement to a normalised operation verb. */
    private String detectOperationVerb(SQLStatement stmt) {
        if (stmt instanceof SQLSelectStatement) return "SELECT";
        if (stmt instanceof SQLInsertStatement) return "INSERT";
        if (stmt instanceof SQLUpdateStatement) return "UPDATE";
        if (stmt instanceof SQLDeleteStatement) return "DELETE";
        if (stmt instanceof SQLMergeStatement) return "MERGE";
        if (stmt instanceof SQLCreateTableStatement) return "CREATE";
        if (stmt instanceof SQLAlterTableStatement) return "ALTER";
        if (stmt instanceof SQLDropTableStatement) return "DROP";
        if (stmt instanceof SQLTruncateStatement) return "TRUNCATE";
        return stmt.getClass().getSimpleName();
    }

    /** Translates Druid's per-table counters into the SDK's OperationType. */
    private OperationType tableOperationType(TableStat ts) {
        if (ts == null) {
            return OperationType.UNKNOWN;
        }
        if (ts.getCreateCount() > 0) return OperationType.CREATE;
        if (ts.getAlterCount() > 0) return OperationType.ALTER;
        if (ts.getDropCount() > 0) return OperationType.DROP;
        if (ts.getInsertCount() > 0 || ts.getUpdateCount() > 0 || ts.getDeleteCount() > 0
                || ts.getMergeCount() > 0) {
            return OperationType.WRITE;
        }
        // Default (including getSelectCount() > 0) is READ.
        return OperationType.READ;
    }

    /**
     * Picks the most informative clause type for a column.
     *
     * <p>Order-by columns are not attributed by Druid's {@code SchemaStatVisitor},
     * so {@link FieldInfo.FieldType#ORDER_BY_FIELD} is never produced here.
     */
    private FieldInfo.FieldType fieldTypeOf(TableStat.Column column) {
        if (column.isWhere()) return FieldInfo.FieldType.WHERE_FIELD;
        if (column.isJoin()) return FieldInfo.FieldType.JOIN_FIELD;
        if (column.isGroupBy()) return FieldInfo.FieldType.GROUP_BY_FIELD;
        if (column.isHaving()) return FieldInfo.FieldType.HAVING_FIELD;
        return FieldInfo.FieldType.SELECT_FIELD;
    }

    /** Normalises an unattributed table name into a stable placeholder. */
    private static String normalizeTable(String table) {
        if (table == null || table.isEmpty() || "*".equals(table)) {
            return "UNKNOWN";
        }
        return table;
    }

    /** Normalises the wildcard column into a stable placeholder. */
    private static String normalizeColumn(String column) {
        return "*".equals(column) ? "ALL_COLUMNS" : column;
    }
}
