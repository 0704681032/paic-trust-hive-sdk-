package com.paic.trust.hive.formatter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.paic.trust.hive.model.FieldInfo;
import com.paic.trust.hive.model.ParseResult;
import com.paic.trust.hive.model.TableFieldGroup;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Renders {@link ParseResult}s as JSON using a single shared {@link ObjectMapper}.
 *
 * <p>Static helpers are kept for backwards-friendly one-line usage:
 * <pre>
 *   String json = JsonFormatter.toJson(parser.parseAll(sql));
 * </pre>
 */
public final class JsonFormatter {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    static {
        MAPPER.enable(SerializationFeature.INDENT_OUTPUT);
        MAPPER.disable(SerializationFeature.FAIL_ON_EMPTY_BEANS);
    }

    private JsonFormatter() {
    }

    /** Exposes the shared mapper so callers can (de)serialise the model directly. */
    public static ObjectMapper mapper() {
        return MAPPER;
    }

    /** Serialises one or more parse results into a pretty-printed JSON string. */
    public static String toJson(ParseResult... results) {
        try {
            return MAPPER.writeValueAsString(asJson(results));
        } catch (Exception e) {
            return "{\"error\":\"Failed to render JSON: " + escape(e.getMessage()) + "\"}";
        }
    }

    public static String toJson(List<ParseResult> results) {
        return toJson(results.toArray(new ParseResult[0]));
    }

    /** Builds a stable, model-independent map representation (useful for direct logging). */
    public static List<Map<String, Object>> asJson(ParseResult... results) {
        List<Map<String, Object>> out = new ArrayList<>(results.length);
        for (ParseResult r : results) {
            out.add(toMap(r));
        }
        return out;
    }

    private static Map<String, Object> toMap(ParseResult result) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("statementIndex", result.getStatementIndex());
        map.put("operationType", result.getOperationType());
        map.put("hasError", result.hasError());
        if (result.hasError()) {
            map.put("error", result.getError());
        }
        if (result.hasWarning()) {
            map.put("warning", result.getWarning());
        }
        if (result.getSql() != null) {
            map.put("sql", result.getSql());
        }

        List<Map<String, Object>> tables = new ArrayList<>();
        for (TableFieldGroup g : result.getTableFieldGroups()) {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("tableName", g.getTableName());
            if (g.getTableAlias() != null) {
                t.put("tableAlias", g.getTableAlias());
            }
            t.put("operationType", g.getOperationType() != null ? g.getOperationType().name() : null);
            t.put("tableOrder", g.getTableOrder());

            List<Map<String, Object>> cols = new ArrayList<>();
            for (FieldInfo f : g.getFields()) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("name", f.getFieldName());
                if (f.getFieldAlias() != null) {
                    c.put("alias", f.getFieldAlias());
                }
                c.put("type", f.getFieldType() != null ? f.getFieldType().name() : null);
                c.put("order", f.getOrder());
                if (f.getExpression() != null) {
                    c.put("expression", f.getExpression());
                }
                cols.add(c);
            }
            t.put("fields", cols);
            tables.add(t);
        }
        map.put("tables", tables);
        return map;
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
