package com.paic.trust.hive.parser;

import lombok.*;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TableFieldGroup {
    private String tableName;
    private String tableAlias;
    private TableOperationType operationType;
    private int tableOrder; // 表的执行顺序
    @Builder.Default
    private List<FieldInfo> fields = new ArrayList<>();

    public enum TableOperationType {
        READ, WRITE, UNKNOWN
    }

    // 按字段执行顺序排序
    public void sortFieldsByOrder() {
        fields.sort((f1, f2) -> {
            // 首先按执行顺序排序
            int orderCompare = Integer.compare(f1.getOrder(), f2.getOrder());
            if (orderCompare != 0) {
                return orderCompare;
            }
            // 如果执行顺序相同，按字段名排序
            return f1.getFieldName().compareTo(f2.getFieldName());
        });
    }
}