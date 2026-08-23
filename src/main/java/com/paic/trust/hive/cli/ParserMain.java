package com.paic.trust.hive.cli;

import com.paic.trust.hive.HiveSqlParser;
import com.paic.trust.hive.model.FieldInfo;
import com.paic.trust.hive.model.ParseResult;
import com.paic.trust.hive.model.TableFieldGroup;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Scanner;

/**
 * Interactive command-line front-end for {@link HiveSqlParser}.
 *
 * <p>Usage:
 * <ul>
 *   <li>{@code java -jar hive-sql-parser.jar "SELECT ..."} — parse one SQL string given as args</li>
 *   <li>{@code java -jar hive-sql-parser.jar} — enter REPL; type {@code exit} to quit</li>
 * </ul>
 */
public final class ParserMain {

    private ParserMain() {
    }

    public static void main(String[] args) {
        HiveSqlParser parser = HiveSqlParser.forHive();

        if (args.length > 0) {
            parseAndPrint(parser, String.join(" ", args));
        } else {
            repl(parser);
        }
    }

    private static void repl(HiveSqlParser parser) {
        System.out.println("Hive SQL Parser SDK");
        System.out.println("Enter SQL statements (type 'exit' to quit):");
        System.out.println("Multiple statements may be separated by ';'");
        System.out.println();

        Scanner scanner = new Scanner(System.in);
        while (true) {
            System.out.print("SQL> ");
            System.out.flush();
            String input;
            try {
                input = scanner.nextLine();
            } catch (NoSuchElementException eof) {
                // stdin closed (Ctrl+D / piped input exhausted) — treat as exit
                break;
            }
            String trimmed = input.trim();
            if ("exit".equalsIgnoreCase(trimmed)) {
                break;
            }
            if (!trimmed.isEmpty()) {
                parseAndPrint(parser, input);
            }
        }
        scanner.close();
    }

    private static void parseAndPrint(HiveSqlParser parser, String sql) {
        try {
            List<ParseResult> results = parser.parseAll(sql);

            for (int i = 0; i < results.size(); i++) {
                ParseResult result = results.get(i);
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
                            " [" + (group.getOperationType() != null ? group.getOperationType() : "?") + "]" +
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
