package com.paic.trust.hive.parser;

import com.alibaba.druid.sql.SQLUtils;
import com.alibaba.druid.sql.ast.SQLStatement;
import com.alibaba.druid.sql.ast.statement.*;
import com.alibaba.druid.sql.visitor.SchemaStatVisitor;
import com.alibaba.druid.stat.TableStat;
import com.alibaba.druid.util.JdbcConstants;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.util.*;

public class DruidSQLParserUtil {

    private static final ObjectMapper objectMapper = new ObjectMapper();


    static {
        // 配置 ObjectMapper 美化 JSON 输出
        objectMapper.enable(SerializationFeature.INDENT_OUTPUT);
        objectMapper.disable(SerializationFeature.FAIL_ON_EMPTY_BEANS);
    }

    /**
     * 解析 SQL，提取表和字段，并返回 JSON 字符串
     * @param sql SQL语句
     * @return JSON 字符串
     */
    public static String parseSQLToJSON(String sql) {
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Set<String>> tablesColumns = new LinkedHashMap<>();
        Set<String> tables = new LinkedHashSet<>();
        Set<String> columns = new LinkedHashSet<>();

        try {
            List<SQLStatement> stmtList = SQLUtils.parseStatements(sql, JdbcConstants.HIVE);

            for (SQLStatement stmt : stmtList) {
                SchemaStatVisitor visitor = SQLUtils.createSchemaStatVisitor(JdbcConstants.HIVE);
                stmt.accept(visitor);

                // 提取表信息
                Map<TableStat.Name, TableStat> tableMap = visitor.getTables();
                for (Map.Entry<TableStat.Name, TableStat> entry : tableMap.entrySet()) {
                    String tableName = entry.getKey().getName();
                    tables.add(tableName);
                }

                // 提取字段信息
                Collection<TableStat.Column> columnList = visitor.getColumns();
                for (TableStat.Column column : columnList) {
                    String tableName = column.getTable();
                    String columnName = column.getName();

                    // 处理表名为空的情况（如计算字段、字面量等）
                    if (tableName == null || tableName.isEmpty() || "*".equals(tableName)) {
                        tableName = "UNKNOWN";
                    }

                    // 处理字段名为 * 的情况
                    if ("*".equals(columnName)) {
                        columnName = "ALL_COLUMNS";
                    }

                    tablesColumns.computeIfAbsent(tableName, k -> new LinkedHashSet<>()).add(columnName);
                    columns.add(columnName);
                }

                // 根据语句类型添加额外信息
                if (stmt instanceof SQLSelectStatement) {
                    result.put("statementType", "SELECT");
                } else if (stmt instanceof SQLInsertStatement) {
                    result.put("statementType", "INSERT");
                } else if (stmt instanceof SQLUpdateStatement) {
                    result.put("statementType", "UPDATE");
                } else if (stmt instanceof SQLDeleteStatement) {
                    result.put("statementType", "DELETE");
                } else {
                    result.put("statementType", stmt.getClass().getSimpleName());
                }
            }

            result.put("tables", tables);
            result.put("columns", columns);
            result.put("tableColumns", tablesColumns);

            // 转为 JSON 格式
            return objectMapper.writeValueAsString(result);
        } catch (Exception e) {
            Map<String, Object> errorResult = new LinkedHashMap<>();
            errorResult.put("error", e.getMessage());
            errorResult.put("sql", sql);

            try {
                return objectMapper.writeValueAsString(errorResult);
            } catch (Exception ex) {
                return "{\"error\": \"Failed to parse SQL\"}";
            }
        }
    }

    public static void main(String[] args) {
        // 基础测试用例
        List<String> basicSqlQueries = Arrays.asList(
                // 1. 基础查询
                "SELECT employee_id, department, salary FROM employees WHERE salary > 5000",

                // 2. 使用 JOIN 和 WHERE 条件
                "SELECT e.employee_id, e.salary, d.department_name " +
                        "FROM employees e JOIN departments d ON e.department_id = d.department_id " +
                        "WHERE e.salary > 5000 AND d.department_name = 'HR'",

                // 3. 聚合查询 (GROUP BY 和 HAVING)
                "SELECT department_id, AVG(salary) AS avg_salary " +
                        "FROM employees " +
                        "GROUP BY department_id " +
                        "HAVING AVG(salary) > 6000"
        );

        // 高级测试用例
        List<String> advancedSqlQueries = Arrays.asList(
                // 4. 使用 CTE (WITH 子句)
                "WITH dept_avg AS (SELECT department_id, AVG(salary) AS avg_sal FROM employees GROUP BY department_id) " +
                        "SELECT e.employee_id, e.salary, d.avg_sal " +
                        "FROM employees e JOIN dept_avg d ON e.department_id = d.department_id " +
                        "WHERE e.salary > d.avg_sal",

                // 5. 使用窗口函数 ROW_NUMBER()
                "SELECT employee_id, salary, " +
                        "ROW_NUMBER() OVER (PARTITION BY department_id ORDER BY salary DESC) AS rn " +
                        "FROM employees",

                // 6. 使用 LATERAL VIEW 和 explode
                "SELECT employee_id, skill " +
                        "FROM employees " +
                        "LATERAL VIEW explode(skills) t AS skill",

                // 7. UNION ALL 查询
                "SELECT employee_id, salary FROM employees WHERE department_id = 1 " +
                        "UNION ALL " +
                        "SELECT employee_id, salary FROM employees WHERE department_id = 2",

                // 8. 嵌套子查询 + 聚合
                "SELECT department_id, employee_id " +
                        "FROM employees e1 " +
                        "WHERE salary = (SELECT MAX(salary) FROM employees e2 WHERE e2.department_id = e1.department_id)",

                // 9. GROUPING SETS
                "SELECT department_id, job_title, COUNT(*) AS cnt " +
                        "FROM employees " +
                        "GROUP BY department_id, job_title " +
                        "GROUPING SETS ((department_id), (job_title), ())",

                // 10. 复杂 CASE WHEN 嵌套
                "SELECT employee_id, " +
                        "CASE " +
                        "WHEN salary > 10000 THEN 'Tier 1' " +
                        "WHEN salary > 8000 THEN " +
                        "    CASE WHEN department_id = 5 THEN 'Tier 2 Special' ELSE 'Tier 2' END " +
                        "ELSE 'Tier 3' " +
                        "END AS salary_tier " +
                        "FROM employees",

                // 11. 多层 JOIN + 子查询过滤
                "SELECT e.employee_id, d.department_name, p.project_name " +
                        "FROM employees e " +
                        "JOIN departments d ON e.department_id = d.department_id " +
                        "JOIN (" +
                        "    SELECT employee_id, project_name " +
                        "    FROM project_assignments " +
                        "    WHERE start_date > '2023-01-01'" +
                        ") p ON e.employee_id = p.employee_id " +
                        "WHERE d.location = 'New York'",

                // 12. 使用 RANK 和 DENSE_RANK
                "SELECT employee_id, salary, " +
                        "DENSE_RANK() OVER (ORDER BY salary DESC) AS dense_rank, " +
                        "RANK() OVER (ORDER BY salary DESC) AS rank " +
                        "FROM employees",

                // 13. INSERT 语句
                "INSERT OVERWRITE TABLE top_earners " +
                        "SELECT employee_id, salary " +
                        "FROM employees " +
                        "WHERE salary > (SELECT AVG(salary) FROM employees)",

                // 14. UPDATE 语句
                "UPDATE employees SET salary = salary * 1.1 WHERE department_id = 1",

                // 15. DELETE 语句
                "DELETE FROM employees WHERE employee_id = 1001",

                // 16. 复杂的多表关联
                "SELECT e.employee_id, e.first_name, e.last_name, d.department_name, l.location_name, c.country_name " +
                        "FROM employees e " +
                        "JOIN departments d ON e.department_id = d.department_id " +
                        "JOIN locations l ON d.location_id = l.location_id " +
                        "JOIN countries c ON l.country_id = c.country_id " +
                        "WHERE e.hire_date > '2020-01-01'"
        );

        System.out.println("=== 基础测试用例 ===");
        testSqlQueries(basicSqlQueries);

        System.out.println("\n=== 高级测试用例 ===");
        testSqlQueries(advancedSqlQueries);
    }

    private static void testSqlQueries(List<String> sqlQueries) {
        for (int i = 0; i < sqlQueries.size(); i++) {
            String sql = sqlQueries.get(i);
            System.out.println("测试用例 " + (i + 1) + ":");
            System.out.println("SQL: " + sql);
            System.out.println("解析结果:");
            String jsonOutput = parseSQLToJSON(sql);
            System.out.println(jsonOutput);
            System.out.println("----------------------------------------");
        }
    }
}