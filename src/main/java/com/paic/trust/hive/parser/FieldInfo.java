package com.paic.trust.hive.parser;

import lombok.*;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FieldInfo {
    private String fieldName;
    private String fieldAlias;
    private FieldType fieldType;
    private int order; // 执行顺序
    private String expression; // 完整表达式（用于复杂字段）

    public enum FieldType {
        SELECT_FIELD, WHERE_FIELD, JOIN_FIELD, GROUP_BY_FIELD, ORDER_BY_FIELD, HAVING_FIELD
    }
}