package com.paic.trust.hive.model;

/**
 * Describes how a table or statement touches data.
 *
 * <p>Statement-level type reflects the SQL verb ({@code SELECT}/{@code INSERT}/...).
 * Table-level type reflects the per-table role (a table read in a {@code SELECT} is
 * {@link #READ}; the target table of an {@code INSERT} is {@link #WRITE}; a table in
 * {@code CREATE TABLE} is {@link #CREATE}).
 */
public enum OperationType {
    READ,
    WRITE,
    CREATE,
    ALTER,
    DROP,
    UNKNOWN;

    /**
     * Parses a free-form verb name (case-insensitive) into an operation type.
     * Falls back to {@link #UNKNOWN} for unrecognised input or {@code null}.
     */
    public static OperationType fromVerb(String verb) {
        if (verb == null) {
            return UNKNOWN;
        }
        switch (verb.trim().toUpperCase()) {
            case "SELECT":
                return READ;
            case "INSERT":
            case "UPDATE":
            case "DELETE":
            case "MERGE":
                return WRITE;
            case "CREATE":
                return CREATE;
            case "ALTER":
                return ALTER;
            case "DROP":
            case "TRUNCATE":
                return DROP;
            default:
                return UNKNOWN;
        }
    }
}
