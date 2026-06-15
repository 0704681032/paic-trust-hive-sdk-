package com.paic.trust.hive.parser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.paic.trust.hive.parser.DruidSQLParserUtil.parseSQLToJSON;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DruidSQLParserTest {

    @Test
    @DisplayName("测试复杂嵌套SQL查询")
    public void testComplexNestedQuery() {
        String sql = "SELECT " +
                "    main_result.employee_name, " +
                "    main_result.department_name, " +
                "    main_result.salary, " +
                "    main_result.bonus_ratio, " +
                "    main_result.performance_score, " +
                "    dept_stats.avg_dept_salary, " +
                "    dept_stats.dept_headcount, " +
                "    CASE " +
                "        WHEN main_result.salary > dept_stats.avg_dept_salary * 1.2 THEN 'Above Average' " +
                "        WHEN main_result.salary > dept_stats.avg_dept_salary THEN 'Average' " +
                "        ELSE 'Below Average' " +
                "    END as salary_category, " +
                "    RANK() OVER (PARTITION BY main_result.department_id ORDER BY main_result.salary DESC) as salary_rank " +
                "FROM ( " +
                "    SELECT " +
                "        e.id as employee_id, " +
                "        CONCAT(e.first_name, ' ', e.last_name) as employee_name, " +
                "        e.salary, " +
                "        e.department_id, " +
                "        d.department_name, " +
                "        p.performance_score, " +
                "        CASE " +
                "            WHEN e.years_of_service > 10 THEN 0.15 " +
                "            WHEN e.years_of_service > 5 THEN 0.10 " +
                "            ELSE 0.05 " +
                "        END as bonus_ratio " +
                "    FROM employees e " +
                "    JOIN departments d ON e.department_id = d.id " +
                "    LEFT JOIN ( " +
                "        SELECT " +
                "            employee_id, " +
                "            AVG(score) as performance_score " +
                "        FROM performance_reviews " +
                "        WHERE review_year = 2023 " +
                "        GROUP BY employee_id " +
                "        HAVING AVG(score) >= 3.0 " +
                "    ) p ON e.id = p.employee_id " +
                "    WHERE e.status = 'ACTIVE' " +
                "      AND e.hire_date <= '2023-01-01' " +
                "      AND ( " +
                "          e.salary > ( " +
                "              SELECT AVG(salary) * 0.8 " +
                "              FROM employees e2 " +
                "              WHERE e2.department_id = e.department_id " +
                "          ) " +
                "          OR p.performance_score > 4.0 " +
                "      ) " +
                ") main_result " +
                "JOIN ( " +
                "    SELECT " +
                "        dept_id, " +
                "        AVG(emp_salary) as avg_dept_salary, " +
                "        COUNT(*) as dept_headcount, " +
                "        MAX(emp_salary) as max_dept_salary " +
                "    FROM ( " +
                "        SELECT " +
                "            e3.department_id as dept_id, " +
                "            e3.salary as emp_salary " +
                "        FROM employees e3 " +
                "        WHERE e3.status = 'ACTIVE' " +
                "    ) active_employees " +
                "    GROUP BY dept_id " +
                "    HAVING COUNT(*) >= 3 " +
                ") dept_stats ON main_result.department_id = dept_stats.dept_id " +
                "LEFT JOIN project_assignments pa ON main_result.employee_id = pa.employee_id " +
                "    AND pa.assignment_status = 'ACTIVE' " +
                "WHERE main_result.performance_score IS NOT NULL " +
                "  AND dept_stats.avg_dept_salary > 60000 " +
                "ORDER BY main_result.salary DESC, main_result.employee_name ASC " +
                "LIMIT 100";

        System.out.println("=== 测试复杂嵌套SQL查询 ===");
        System.out.println("SQL: " + sql);
        System.out.println("解析结果:");
        String jsonOutput = parseSQLToJSON(sql);
        System.out.println(jsonOutput);


        // 判断 JSON 输出包含必要的表和字段
        assertTrue(jsonOutput.contains("\"employees\""));
        assertTrue(jsonOutput.contains("\"departments\""));
        assertTrue(jsonOutput.contains("\"performance_reviews\""));
        assertTrue(jsonOutput.contains("\"project_assignments\""));
    }

}
