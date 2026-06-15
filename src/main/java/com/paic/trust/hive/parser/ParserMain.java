package com.paic.trust.hive.parser;


import java.util.List;
import java.util.Scanner;

public class ParserMain {

    public static void main(String[] args) {
        DruidHiveSqlParser parser = new DruidHiveSqlParser();

        if (args.length > 0) {
            // 命令行参数模式
            String sql = String.join(" ", args);
            parseAndPrint(parser, sql);
        } else {
            // 交互模式
            System.out.println("Hive SQL Parser SDK");
            System.out.println("Enter SQL statements (type 'exit' to quit):");
            System.out.println("Multiple statements should be separated by ';'");
            System.out.println();

            Scanner scanner = new Scanner(System.in);
            while (true) {
                System.out.print("SQL> ");
                String input = scanner.nextLine();
                if ("exit".equalsIgnoreCase(input.trim())) {
                    break;
                }
                if (!input.trim().isEmpty()) {
                    parseAndPrint(parser, input);
                }
            }
            scanner.close();
        }
    }

    private static void parseAndPrint(DruidHiveSqlParser parser, String sql) {
        try {
            List<SqlParseResult> results = parser.parseMultipleSql(sql);

            for (int i = 0; i < results.size(); i++) {
                SqlParseResult result = results.get(i);
                System.out.println("=== Statement " + (i + 1) + " ===");

                if (result.hasError()) {
                    System.out.println("Error: " + result.getError());
                    continue;
                }

                System.out.println("Operation: " + result.getOperationType());
                System.out.println("SQL: " + result.getSql());
                System.out.println();

                System.out.println("Tables and Fields (sorted by execution order):");
                for (TableFieldGroup group : result.getTableFieldGroups()) {
                    System.out.println("  Table: " + group.getTableName() +
                            (group.getTableAlias() != null ? " (alias: " + group.getTableAlias() + ")" : "") +
                            " [Order: " + group.getTableOrder() + "]");

                    for (FieldInfo field : group.getFields()) {
                        System.out.println("    Field: " + field.getFieldName() +
                                (field.getFieldAlias() != null ? " (alias: " + field.getFieldAlias() + ")" : "") +
                                " [Type: " + field.getFieldType() + ", Order: " + field.getOrder() + "]" +
                                (field.getExpression() != null ? " [Expression: " + field.getExpression() + "]" : ""));
                    }
                }
                System.out.println();
            }
        } catch (Exception e) {
            System.err.println("Error parsing SQL: " + e.getMessage());
            e.printStackTrace();
        }
    }
}