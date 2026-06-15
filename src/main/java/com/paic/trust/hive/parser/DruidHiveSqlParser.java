package com.paic.trust.hive.parser;

import com.alibaba.druid.sql.ast.*;
import com.alibaba.druid.sql.ast.expr.*;
import com.alibaba.druid.sql.ast.statement.*;
import com.alibaba.druid.sql.parser.SQLParserUtils;
import com.alibaba.druid.sql.parser.SQLStatementParser;
import com.alibaba.druid.util.JdbcConstants;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
public class DruidHiveSqlParser {

    public List<SqlParseResult> parseMultipleSql(String sql) {
        if (sql == null || sql.trim().isEmpty()) {
            return new ArrayList<>();
        }

        List<SqlParseResult> results = new ArrayList<>();
        String[] statements = sql.split(";");

        for (int i = 0; i < statements.length; i++) {
            String statement = statements[i].trim();
            if (!statement.isEmpty()) {
                try {
                    SqlParseResult result = parseSingleSql(statement);
                    result.setStatementIndex(i);
                    result.setSql(statement);
                    results.add(result);
                } catch (Exception e) {
                    log.error("Failed to parse SQL statement {}: {}", i, statement, e);
                    SqlParseResult errorResult = SqlParseResult.builder()
                            .sql(statement)
                            .statementIndex(i)
                            .error("Parse exception: " + e.getMessage())
                            .build();
                    results.add(errorResult);
                }
            }
        }

        return results;
    }

    public SqlParseResult parseSingleSql(String sql) {
        if (sql == null || sql.trim().isEmpty()) {
            return SqlParseResult.builder()
                    .error("SQL is null or empty")
                    .build();
        }

        try {
            SQLStatementParser parser = SQLParserUtils.createSQLStatementParser(sql, JdbcConstants.MYSQL);
            List<SQLStatement> statements = parser.parseStatementList();

            SqlParseResult result = SqlParseResult.builder().build();
            if (!statements.isEmpty()) {
                SQLStatement statement = statements.get(0);
                result.setOperationType(statement.getClass().getSimpleName());

                // 只收集真实的表和字段
                Map<String, TableFieldGroup> realTables = new HashMap<>();

                collectRealTablesAndFields(statement, realTables);

                // 将结果添加到返回对象
                result.getTableFieldGroups().addAll(realTables.values());
            }

            return result;
        } catch (Exception e) {
            log.error("Parse exception for SQL: {}", sql, e);
            return SqlParseResult.builder()
                    .error("Parse error: " + e.getMessage())
                    .build();
        }
    }

    private void collectRealTablesAndFields(SQLStatement statement, Map<String, TableFieldGroup> realTables) {
        try {
            if (statement instanceof SQLSelectStatement) {
                SQLSelectStatement selectStmt = (SQLSelectStatement) statement;
                SQLSelect select = selectStmt.getSelect();
                if (select != null) {
                    collectFromSelect(select, realTables);
                }
            }
        } catch (Exception e) {
            log.warn("Error collecting tables and fields", e);
        }
    }

    private void collectFromSelect(SQLSelect select, Map<String, TableFieldGroup> realTables) {
        try {
            SQLSelectQuery query = select.getQuery();
            if (query instanceof SQLSelectQueryBlock) {
                collectFromQueryBlock((SQLSelectQueryBlock) query, realTables);
            } else if (query instanceof SQLUnionQuery) {
                SQLUnionQuery union = (SQLUnionQuery) query;
                if (union.getLeft() instanceof SQLSelectQueryBlock) {
                    collectFromQueryBlock((SQLSelectQueryBlock) union.getLeft(), realTables);
                }
                if (union.getRight() instanceof SQLSelectQueryBlock) {
                    collectFromQueryBlock((SQLSelectQueryBlock) union.getRight(), realTables);
                }
            }
        } catch (Exception e) {
            log.warn("Error collecting from select", e);
        }
    }

    private void collectFromQueryBlock(SQLSelectQueryBlock queryBlock, Map<String, TableFieldGroup> realTables) {
        try {
            // 收集FROM子句中的真实表
            SQLTableSource from = queryBlock.getFrom();
            if (from != null) {
                collectTables(from, realTables);
            }

            // 收集SELECT列表中的字段
            List<SQLSelectItem> selectList = queryBlock.getSelectList();
            if (selectList != null) {
                for (SQLSelectItem item : selectList) {
                    collectFields(item.getExpr(), realTables);
                }
            }

            // 收集WHERE子句中的字段
            SQLExpr where = queryBlock.getWhere();
            if (where != null) {
                collectFields(where, realTables);
            }

            // 收集GROUP BY子句中的字段
            SQLSelectGroupByClause groupBy = queryBlock.getGroupBy();
            if (groupBy != null) {
                List<SQLExpr> items = groupBy.getItems();
                if (items != null) {
                    for (SQLExpr expr : items) {
                        collectFields(expr, realTables);
                    }
                }
            }

            // 收集ORDER BY子句中的字段
            SQLOrderBy orderBy = queryBlock.getOrderBy();
            if (orderBy != null) {
                List<SQLSelectOrderByItem> orderByItems = orderBy.getItems();
                if (orderByItems != null) {
                    for (SQLSelectOrderByItem orderByItem : orderByItems) {
                        collectFields(orderByItem.getExpr(), realTables);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Error collecting from query block", e);
        }
    }

    private void collectTables(SQLTableSource tableSource, Map<String, TableFieldGroup> realTables) {
        if (tableSource == null) return;

        try {
            if (tableSource instanceof SQLExprTableSource) {
                SQLExprTableSource exprTableSource = (SQLExprTableSource) tableSource;
                String tableName = getRealTableName(exprTableSource.getExpr());
                String alias = exprTableSource.getAlias();

                // 只添加真实的表（不是子查询虚拟表）
                if (tableName != null && !tableName.isEmpty() && !tableName.contains("SUBQUERY")) {
                    if (!realTables.containsKey(tableName)) {
                        TableFieldGroup group = TableFieldGroup.builder()
                                .tableName(tableName)
                                .tableAlias(alias)
                                .operationType(TableFieldGroup.TableOperationType.READ)
                                .tableOrder(realTables.size())
                                .build();
                        realTables.put(tableName, group);
                    }
                }

            } else if (tableSource instanceof SQLJoinTableSource) {
                SQLJoinTableSource join = (SQLJoinTableSource) tableSource;
                collectTables(join.getLeft(), realTables);
                collectTables(join.getRight(), realTables);

            } else if (tableSource instanceof SQLSubqueryTableSource) {
                SQLSubqueryTableSource subquery = (SQLSubqueryTableSource) tableSource;
                // 递归处理子查询内部的真实表
                SQLSelect select = subquery.getSelect();
                if (select != null) {
                    collectFromSelect(select, realTables);
                }
            }
        } catch (Exception e) {
            log.warn("Error collecting tables", e);
        }
    }

    private void collectFields(SQLExpr expr, Map<String, TableFieldGroup> realTables) {
        if (expr == null) return;

        try {
            if (expr instanceof SQLIdentifierExpr) {
                // 简单字段名，添加到所有真实表中
                SQLIdentifierExpr identifier = (SQLIdentifierExpr) expr;
                String fieldName = identifier.getName();
                addFieldToAllTables(fieldName, realTables);

            } else if (expr instanceof SQLPropertyExpr) {
                // 表名.字段名格式
                SQLPropertyExpr propertyExpr = (SQLPropertyExpr) expr;
                String owner = propertyExpr.getOwnernName();
                String fieldName = propertyExpr.getName();

                // 尝试找到对应的表
                boolean fieldAdded = false;
                for (TableFieldGroup group : realTables.values()) {
                    // 检查表名或别名是否匹配
                    if (group.getTableName().equals(owner) ||
                            (group.getTableAlias() != null && group.getTableAlias().equals(owner))) {
                        addFieldToTable(group, fieldName);
                        fieldAdded = true;
                        break;
                    }
                }

                // 如果没找到对应表，添加到所有表中
                if (!fieldAdded) {
                    addFieldToAllTables(fieldName, realTables);
                }

            } else if (expr instanceof SQLBinaryOpExpr) {
                SQLBinaryOpExpr binaryExpr = (SQLBinaryOpExpr) expr;
                collectFields(binaryExpr.getLeft(), realTables);
                collectFields(binaryExpr.getRight(), realTables);

            } else if (expr instanceof SQLMethodInvokeExpr) {
                SQLMethodInvokeExpr methodExpr = (SQLMethodInvokeExpr) expr;
                List<SQLExpr> parameters = methodExpr.getParameters();
                if (parameters != null) {
                    for (SQLExpr param : parameters) {
                        collectFields(param, realTables);
                    }
                }

            } else if (expr instanceof SQLQueryExpr) {
                SQLQueryExpr queryExpr = (SQLQueryExpr) expr;
                SQLSelect select = queryExpr.getSubQuery();
                if (select != null) {
                    collectFromSelect(select, realTables);
                }

            } else if (expr instanceof SQLCaseExpr) {
                SQLCaseExpr caseExpr = (SQLCaseExpr) expr;
                List<SQLCaseExpr.Item> items = caseExpr.getItems();
                if (items != null) {
                    for (SQLCaseExpr.Item item : items) {
                        collectFields(item.getConditionExpr(), realTables);
                        collectFields(item.getValueExpr(), realTables);
                    }
                }
                if (caseExpr.getElseExpr() != null) {
                    collectFields(caseExpr.getElseExpr(), realTables);
                }
            }
        } catch (Exception e) {
            log.warn("Error collecting fields", e);
        }
    }

    private void addFieldToAllTables(String fieldName, Map<String, TableFieldGroup> realTables) {
        for (TableFieldGroup group : realTables.values()) {
            addFieldToTable(group, fieldName);
        }
    }

    private void addFieldToTable(TableFieldGroup group, String fieldName) {
        // 避免重复添加相同字段
        boolean exists = group.getFields().stream()
                .anyMatch(f -> f.getFieldName().equals(fieldName));

        if (!exists) {
            FieldInfo fieldInfo = FieldInfo.builder()
                    .fieldName(fieldName)
                    .fieldType(FieldInfo.FieldType.SELECT_FIELD) // 简化处理，统一标记为SELECT_FIELD
                    .order(0)
                    .build();
            group.getFields().add(fieldInfo);
        }
    }

    private String getRealTableName(SQLExpr expr) {
        if (expr instanceof SQLIdentifierExpr) {
            return ((SQLIdentifierExpr) expr).getName();
        } else if (expr instanceof SQLPropertyExpr) {
            SQLPropertyExpr propertyExpr = (SQLPropertyExpr) expr;
            return propertyExpr.getOwnernName() + "." + propertyExpr.getName();
        }
        return expr != null ? expr.toString() : null;
    }
}