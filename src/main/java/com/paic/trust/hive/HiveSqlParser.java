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
        this.dialect = dialect;
    }

    /** Creates a parser configured for the Hive dialect. */
    public static HiveSqlParser forHive() {
        return new HiveSqlParser(DbType.hive);
    }

    /**
     * Parses a possibly multi-statement SQL string and returns one result per statement.
     *
     * <p>Statement boundaries are determined by Druid's parser, so a {@code ;} that
     * appears inside a string literal or comment does NOT split the input.
     */
    public List<ParseResult> parseAll(String sql) {
        if (sql == null || sql.trim().isEmpty()) {
            return Collections.emptyList();
        }

        List<SQLStatement> statements = safeSplit(sql);
        if (statements.isEmpty()) {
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
     * the first is parsed and the rest are reported in the result's error message.
     */
    public ParseResult parse(String sql) {
        if (sql == null || sql.trim().isEmpty()) {
            return ParseResult.builder().sql(sql).error("SQL is null or empty").build();
        }

        List<SQLStatement> statements = safeSplit(sql);
        if (statements.isEmpty()) {
            return ParseResult.builder().sql(sql).error("No parseable SQL statement found").build();
        }

        ParseResult first = parseStatement(statements.get(0), 0);
        first.setSql(sql);
        if (statements.size() > 1) {
            String warn = "Input contained " + statements.size()
                    + " statements; only the first was parsed. Use parseAll() for multi-statement input.";
            first.setError(first.hasError() ? first.getError() + " | " + warn : warn);
        }
        return first;
    }

    /** Uses Druid's parser to split the input into statements, capturing parse errors. */
    private List<SQLStatement> safeSplit(String sql) {
        try {
            List<SQLStatement> stmts = SQLUtils.parseStatements(sql, dialect);
            return stmts == null ? Collections.emptyList() : stmts;
        } catch (Exception e) {
            log.warn("Failed to split SQL into statements: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    private ParseResult parseStatement(SQLStatement stmt, int index) {
        ParseResult.ParseResultBuilder b = ParseResult.builder().statementIndex(index);

        try {
            SchemaStatVisitor visitor = SQLUtils.createSchemaStatVisitor(dialect);
            stmt.accept(visitor);

            b.operationType(detectOperationVerb(stmt));

            // Look up per-table TableStat (operation counters) once.
            Map<String, TableStat> tableStats = new HashMap<>();
            for (Map.Entry<TableStat.Name, TableStat> e : visitor.getTables().entrySet()) {
                tableStats.put(e.getKey().getName(), e.getValue());
            }

            // Group columns by owning table, preserving first-occurrence order.
            Map<String, TableFieldGroup> groups = new LinkedHashMap<>();
            Map<String, Integer> fieldOrder = new HashMap<>();
            int[] tableCounter = {0};

            for (TableStat.Column column : visitor.getColumns()) {
                String table = normalizeTable(column.getTable());
                TableFieldGroup group = groups.computeIfAbsent(table, k -> TableFieldGroup.builder()
                        .tableName(k)
                        .operationType(tableOperationType(tableStats.get(k)))
                        .tableOrder(++tableCounter[0])
                        .fields(new ArrayList<>())
                        .build());

                String fieldName = normalizeColumn(column.getName());
                int order = fieldOrder.merge(table + '.' + fieldName, 1, Integer::sum);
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

    /** Picks the most informative clause type for a column. */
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
