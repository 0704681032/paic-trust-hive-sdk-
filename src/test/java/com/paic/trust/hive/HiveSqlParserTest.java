package com.paic.trust.hive;

import com.paic.trust.hive.formatter.JsonFormatter;
import com.paic.trust.hive.model.FieldInfo;
import com.paic.trust.hive.model.OperationType;
import com.paic.trust.hive.model.ParseResult;
import com.paic.trust.hive.model.TableFieldGroup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Coverage matrix for {@link HiveSqlParser}: each test targets a behaviour that was
 * either broken in the legacy implementation or is newly introduced.
 */
class HiveSqlParserTest {

    private HiveSqlParser parser;

    @BeforeEach
    void setUp() {
        parser = HiveSqlParser.forHive();
    }

    // ---- helpers ------------------------------------------------------------

    /** Finds a table group by exact table name; fails the test if absent. */
    private static TableFieldGroup table(ParseResult r, String name) {
        return r.getTableFieldGroups().stream()
                .filter(g -> name.equalsIgnoreCase(g.getTableName()))
                .findFirst()
                .orElseGet(() -> fail("expected table '" + name + "' in " + r.getTableFieldGroups()));
    }

    /** Field names of a table, in resolved order. */
    private static List<String> fields(TableFieldGroup g) {
        return g.getFields().stream().map(FieldInfo::getFieldName).collect(Collectors.toList());
    }

    // ---- SELECT basics ------------------------------------------------------

    @Nested
    @DisplayName("SELECT extraction")
    class Select {

        @Test
        @DisplayName("single-table SELECT yields its columns with READ operation")
        void singleTableSelect() {
            ParseResult r = parser.parse("SELECT employee_id, department, salary FROM employees WHERE salary > 5000");

            assertEquals("SELECT", r.getOperationType());
            assertFalse(r.hasError());

            TableFieldGroup t = table(r, "employees");
            assertEquals(OperationType.READ, t.getOperationType());
            assertTrue(fields(t).containsAll(List.of("employee_id", "department", "salary")));

            // the WHERE column is also captured
            FieldInfo salary = t.getFields().stream()
                    .filter(f -> "salary".equals(f.getFieldName()))
                    .findFirst().orElseThrow();
            // salary appears both in SELECT and WHERE; the where-flag wins for type
            assertEquals(FieldInfo.FieldType.WHERE_FIELD, salary.getFieldType());
        }

        @Test
        @DisplayName("JOIN: columns attributed to the correct table, not smeared")
        void joinAttribution() {
            ParseResult r = parser.parse(
                    "SELECT e.employee_id, e.salary, d.department_name " +
                            "FROM employees e JOIN departments d ON e.department_id = d.department_id " +
                            "WHERE e.salary > 5000");

            TableFieldGroup emp = table(r, "employees");
            TableFieldGroup dept = table(r, "departments");

            // employee_id, salary, department_id belong to employees — NOT departments
            assertTrue(fields(emp).contains("employee_id"));
            assertTrue(fields(emp).contains("salary"));
            assertFalse(fields(emp).contains("department_name"));

            assertTrue(fields(dept).contains("department_name"));
            assertFalse(fields(dept).contains("employee_id"));
        }

        @Test
        @DisplayName("subquery as derived table is still resolved to its base tables")
        void derivedTable() {
            ParseResult r = parser.parse(
                    "SELECT employee_id, project_name FROM (" +
                            "  SELECT employee_id, project_name FROM project_assignments WHERE start_date > '2023-01-01'" +
                            ") p");

            assertFalse(r.hasError());
            table(r, "project_assignments");
        }

        @Test
        @DisplayName("UNION ALL resolves tables from both branches")
        void unionAll() {
            ParseResult r = parser.parse(
                    "SELECT employee_id, salary FROM employees WHERE department_id = 1 " +
                            "UNION ALL " +
                            "SELECT employee_id, salary FROM contractors WHERE department_id = 1");

            table(r, "employees");
            table(r, "contractors");
        }

        @Test
        @DisplayName("CTE (WITH) base table is resolved")
        void cte() {
            ParseResult r = parser.parse(
                    "WITH dept_avg AS (SELECT department_id, AVG(salary) AS avg_sal FROM employees GROUP BY department_id) " +
                            "SELECT e.employee_id FROM employees e JOIN dept_avg d ON e.department_id = d.department_id");

            table(r, "employees");
        }

        @Test
        @DisplayName("window functions do not break parsing")
        void windowFunctions() {
            ParseResult r = parser.parse(
                    "SELECT employee_id, salary, " +
                            "ROW_NUMBER() OVER (PARTITION BY department_id ORDER BY salary DESC) AS rn " +
                            "FROM employees");

            assertFalse(r.hasError());
            table(r, "employees");
        }
    }

    // ---- DML / DDL operation types -----------------------------------------

    @Nested
    @DisplayName("DML/DDL operation type detection")
    class DmlDdl {

        @Test
        @DisplayName("INSERT OVERWRITE marks target table as WRITE")
        void insertOverwrite() {
            ParseResult r = parser.parse(
                    "INSERT OVERWRITE TABLE top_earners " +
                            "SELECT employee_id, salary FROM employees WHERE salary > 1");

            assertEquals("INSERT", r.getOperationType());
            assertEquals(OperationType.WRITE, table(r, "top_earners").getOperationType());
            assertEquals(OperationType.READ, table(r, "employees").getOperationType());
        }

        @Test
        @DisplayName("CREATE TABLE is recognised and table marked CREATE")
        void createTable() {
            ParseResult r = parser.parse("CREATE TABLE IF NOT EXISTS metrics (id BIGINT, name STRING)");

            assertEquals("CREATE", r.getOperationType());
            TableFieldGroup t = table(r, "metrics");
            assertEquals(OperationType.CREATE, t.getOperationType());
        }

        @Test
        @DisplayName("DROP TABLE is recognised and table marked DROP")
        void dropTable() {
            ParseResult r = parser.parse("DROP TABLE IF EXISTS old_metrics");

            assertEquals("DROP", r.getOperationType());
            assertEquals(OperationType.DROP, table(r, "old_metrics").getOperationType());
        }

        @Test
        @DisplayName("ALTER TABLE is recognised")
        void alterTable() {
            ParseResult r = parser.parse("ALTER TABLE employees ADD COLUMNS (bonus DECIMAL(10,2))");

            assertEquals("ALTER", r.getOperationType());
            assertEquals(OperationType.ALTER, table(r, "employees").getOperationType());
        }
    }

    // ---- statement splitting & resilience ----------------------------------

    @Nested
    @DisplayName("splitting & malformed input")
    class Splitting {

        @Test
        @DisplayName("multiple statements split by Druid (not naive ';')")
        void multipleStatements() {
            List<ParseResult> rs = parser.parseAll("SELECT a FROM t1; SELECT b FROM t2");

            assertEquals(2, rs.size());
            assertEquals(0, rs.get(0).getStatementIndex());
            assertEquals(1, rs.get(1).getStatementIndex());
            table(rs.get(0), "t1");
            table(rs.get(1), "t2");
        }

        @Test
        @DisplayName("semicolon inside a string literal does not split")
        void semicolonInString() {
            // The naive split(";") bug would have produced 2 statements here.
            List<ParseResult> rs = parser.parseAll(
                    "SELECT 'a;b' AS literal, c FROM t WHERE note = 'end;of;line'");

            assertEquals(1, rs.size(), "string-embedded ';' must not split statements");
        }

        @Test
        @DisplayName("empty / null input returns empty list, not an error result")
        void emptyInput() {
            assertTrue(parser.parseAll(null).isEmpty());
            assertTrue(parser.parseAll("").isEmpty());
            assertTrue(parser.parseAll("   ").isEmpty());
        }

        @Test
        @DisplayName("malformed SQL does not throw; result carries an error or best-effort")
        void malformedSqlIsSafe() {
            assertDoesNotThrow(() -> parser.parseAll("SELECT FROM WHERE !!!"));
        }
    }

    // ---- column ordering & wildcard -----------------------------------------

    @Nested
    @DisplayName("column ordering & wildcard extraction")
    class Ordering {

        @Test
        @DisplayName("field order follows textual first-occurrence sequence")
        void fieldOrderFollowsFirstOccurrence() {
            ParseResult r = parser.parse("SELECT b_col, a_col FROM t");

            TableFieldGroup t = table(r, "t");
            assertEquals(List.of("b_col", "a_col"), fields(t));
            assertEquals(1, t.getFields().get(0).getOrder());
            assertEquals(2, t.getFields().get(1).getOrder());
        }

        @Test
        @DisplayName("SELECT * is normalised to ALL_COLUMNS")
        void wildcardBecomesAllColumns() {
            ParseResult r = parser.parse("SELECT * FROM emp");
            assertFalse(r.hasError());
            assertTrue(fields(table(r, "emp")).contains("ALL_COLUMNS"));
        }
    }

    // ---- more DML/DDL coverage ----------------------------------------------

    @Nested
    @DisplayName("additional DML/DDL coverage")
    class MoreDmlDdl {

        @Test
        @DisplayName("INSERT ... VALUES marks target table WRITE")
        void insertValues() {
            ParseResult r = parser.parse("INSERT INTO tgt VALUES (1, 'a')");
            assertEquals("INSERT", r.getOperationType());
            assertEquals(OperationType.WRITE, table(r, "tgt").getOperationType());
        }

        @Test
        @DisplayName("TRUNCATE TABLE marks the table DROP (consistent with fromVerb)")
        void truncateTable() {
            ParseResult r = parser.parse("TRUNCATE TABLE t3");
            assertEquals("TRUNCATE", r.getOperationType());
            assertEquals(OperationType.DROP, table(r, "t3").getOperationType());
        }

        @Test
        @DisplayName("UPDATE marks the target table WRITE")
        void updateStatement() {
            ParseResult r = parser.parse("UPDATE acct SET bal = 0 WHERE id = 1");
            assertEquals("UPDATE", r.getOperationType());
            assertEquals(OperationType.WRITE, table(r, "acct").getOperationType());
        }

        @Test
        @DisplayName("CREATE TABLE AS SELECT resolves target (CREATE) and source (READ)")
        void createTableAsSelect() {
            ParseResult r = parser.parse("CREATE TABLE tgt2 AS SELECT a FROM src2");
            assertEquals("CREATE", r.getOperationType());
            TableFieldGroup target = table(r, "tgt2");
            TableFieldGroup source = table(r, "src2");
            assertEquals(OperationType.CREATE, target.getOperationType());
            assertEquals(OperationType.READ, source.getOperationType());
            // Orders must be stable, positive and distinct (textual order is a Druid-internal detail)
            assertTrue(target.getTableOrder() > 0);
            assertTrue(source.getTableOrder() > 0);
            assertNotEquals(target.getTableOrder(), source.getTableOrder());
        }
    }

    // ---- error & warning surfacing -------------------------------------------

    @Nested
    @DisplayName("error & warning surfacing")
    class Diagnostics {

        @Test
        @DisplayName("parse() on malformed SQL returns an error result instead of empty/throwing")
        void malformedParseYieldsErrorResult() {
            ParseResult r = parser.parse("SELECT FROM WHERE !!!");
            assertTrue(r.hasError());
            assertTrue(r.getError().startsWith("Parse error"), r.getError());
        }

        @Test
        @DisplayName("parseAll() on malformed SQL yields a single error result")
        void malformedParseAllYieldsErrorResult() {
            List<ParseResult> rs = assertDoesNotThrow(() -> parser.parseAll("SELECT FROM WHERE !!!"));
            assertEquals(1, rs.size());
            assertTrue(rs.get(0).hasError());
        }

        @Test
        @DisplayName("parse() with multiple statements sets a warning, not an error")
        void multiStatementParseSetsWarningNotError() {
            ParseResult r = parser.parse("SELECT a FROM t1; SELECT b FROM t2");
            assertFalse(r.hasError(), () -> "unexpected error: " + r.getError());
            assertTrue(r.hasWarning());
            assertTrue(r.getWarning().contains("parseAll"));
            table(r, "t1");
        }
    }

    // ---- JSON formatter -----------------------------------------------------

    @Test
    @DisplayName("JSON output contains expected tables and columns")
    void jsonOutput() {
        String sql = "SELECT e.id, e.salary FROM employees e JOIN departments d ON e.dept_id = d.id";
        String json = JsonFormatter.toJson(parser.parseAll(sql));

        assertTrue(json.contains("\"employees\""), json);
        assertTrue(json.contains("\"departments\""), json);
        assertTrue(json.contains("\"salary\""), json);
        assertTrue(json.contains("\"SELECT\""), json);
    }

    // ---- the original complex case from the legacy test --------------------

    @Test
    @DisplayName("legacy complex nested query: all four tables resolved")
    void legacyComplexQuery() {
        String sql = "SELECT " +
                "    main_result.employee_name, main_result.salary, " +
                "    CASE WHEN main_result.salary > dept_stats.avg_dept_salary THEN 'A' ELSE 'B' END AS cat " +
                "FROM ( " +
                "    SELECT e.id AS employee_id, e.salary, d.department_name " +
                "    FROM employees e JOIN departments d ON e.department_id = d.id " +
                "    LEFT JOIN ( " +
                "        SELECT employee_id, AVG(score) AS performance_score FROM performance_reviews " +
                "        WHERE review_year = 2023 GROUP BY employee_id HAVING AVG(score) >= 3.0 " +
                "    ) p ON e.id = p.employee_id " +
                ") main_result " +
                "JOIN ( " +
                "    SELECT dept_id, AVG(emp_salary) AS avg_dept_salary FROM (" +
                "        SELECT e3.department_id AS dept_id, e3.salary AS emp_salary FROM employees e3" +
                "    ) active_employees GROUP BY dept_id" +
                ") dept_stats ON main_result.department_id = dept_stats.dept_id";

        ParseResult r = parser.parse(sql);
        assertFalse(r.hasError(), r.getError());
        table(r, "employees");
        table(r, "departments");
        table(r, "performance_reviews");
    }

    // tiny helper to make static-fail readable inside lambdas
    private static <T> T fail(String msg) {
        throw new AssertionError(msg);
    }
}
