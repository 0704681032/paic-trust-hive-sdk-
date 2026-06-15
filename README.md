# Hive SQL Parser SDK

A lightweight Java SDK for parsing **Hive SQL** and extracting the tables and
columns each statement references — including correct column-to-table attribution,
operation types (read / write / create / alter / drop), and robust multi-statement
splitting that survives `;` inside string literals and comments.

Built on top of [Alibaba Druid](https://github.com/alibaba/druid)'s `SchemaStatVisitor`.

## Requirements

- **Java 11** or newer
- Maven 3.6+ (or use the bundled wrapper: `./mvnw`)

## Quick start

```java
import com.paic.trust.hive.HiveSqlParser;
import com.paic.trust.hive.formatter.JsonFormatter;

HiveSqlParser parser = HiveSqlParser.forHive();

// One statement
ParseResult r = parser.parse(
    "SELECT e.id, e.salary, d.name " +
    "FROM employees e JOIN departments d ON e.dept_id = d.id " +
    "WHERE e.salary > 5000");

r.getTableFieldGroups().forEach(g -> {
    System.out.println(g.getTableName() + " (" + g.getOperationType() + ")");
    g.getFields().forEach(f -> System.out.println("  " + f.getFieldName()
        + " [" + f.getFieldType() + "]"));
});

// Multiple statements (correctly split, ';'-in-string safe)
List<ParseResult> all = parser.parseAll("SELECT 1; SELECT 2 FROM t");

// JSON rendering
String json = JsonFormatter.toJson(all);
```

## API

| Type | Method | Purpose |
|------|--------|---------|
| `HiveSqlParser` | `forHive()` | Create a parser for the Hive dialect |
| `HiveSqlParser` | `parse(String)` | Parse a single statement |
| `HiveSqlParser` | `parseAll(String)` | Parse all statements (one result each) |
| `ParseResult` | `toPrettyString()` / `toSimpleString()` | Human-readable rendering |
| `ParseResultFormatter` | `formatDetailed/Summary/Table(...)` | Plain-text table views |
| `JsonFormatter` | `toJson(...)` / `mapper()` | JSON output / shared `ObjectMapper` |

### Result model

- `ParseResult` — one statement: verb, tables, error
- `TableFieldGroup` — a table + its columns + per-table `OperationType`
- `FieldInfo` — a column, with `FieldType` (SELECT / WHERE / JOIN / GROUP_BY / ...) and order
- `OperationType` — `READ` / `WRITE` / `CREATE` / `ALTER` / `DROP` / `UNKNOWN`

## Command-line usage

Build the fat jar and run the interactive REPL:

```bash
./mvnw clean package
java -jar target/hive-sql-parser-1.0.0.jar
# SQL> SELECT a, b FROM t WHERE c > 1
```

Or pass SQL directly as arguments:

```bash
java -jar target/hive-sql-parser-1.0.0.jar "SELECT a FROM t"
```

## Build & test

```bash
./mvnw clean verify   # compile, test, package, sources-jar, javadoc-jar
./mvnw test           # unit tests only
```

## Supported statement types

| Verb | Statement type | Table operation |
|------|----------------|-----------------|
| `SELECT` (incl. JOIN / UNION / CTE / window funcs / subqueries) | `SELECT` | `READ` |
| `INSERT` / `INSERT OVERWRITE` | `INSERT` | `WRITE` (target) |
| `UPDATE` / `DELETE` / `MERGE` | as named | `WRITE` |
| `CREATE TABLE` | `CREATE` | `CREATE` |
| `ALTER TABLE` | `ALTER` | `ALTER` |
| `DROP TABLE` / `TRUNCATE` | `DROP` | `DROP` |

> Note: Hive traditionally requires ACID/transactional tables for `UPDATE`/`DELETE`.
> The SDK still recognises these verbs for cross-dialect compatibility.

## Why a single parser?

Earlier versions shipped two parallel implementations (`DruidHiveSqlParser` doing
hand-written AST traversal, and `DruidSQLParserUtil` using the schema visitor). They
disagreed on dialects (one used MySQL!), split statements with a naive `split(";")`
that broke on string literals, attributed unqualified columns to *every* table, and
only handled `SELECT`. This release consolidates everything onto Druid's
`SchemaStatVisitor`, which solves all of the above natively.

## License

Apache License 2.0. See [LICENSE](LICENSE).
