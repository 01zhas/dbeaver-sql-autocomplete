package dev.sqlghost;

import java.util.List;
import java.util.Optional;

record SqlScenario(String beforeStatement, String afterStatement, String opening,
                   String closing, String qualifier, String typedColumn, List<Binding> visible) {
   record Binding(String alias, String schema, String table, List<String> columns) {}

   record Expected(String schema, String table, List<String> possibleInsertions) {}

   Optional<Expected> expected() {
      return visible.stream().filter(binding -> binding.alias().equals(qualifier)).findFirst()
         .map(binding -> new Expected(binding.schema(), binding.table(), binding.columns().stream()
            .filter(column -> column.startsWith(typedColumn) && column.length() > typedColumn.length())
            .map(column -> column.substring(typedColumn.length())).toList()));
   }

   String beforeCaret() {
      return beforeStatement + opening + qualifier + "." + typedColumn;
   }

   String afterCaret() {
      return closing + afterStatement;
   }

   String sql() {
      return beforeCaret() + afterCaret();
   }

   int cursor() {
      return beforeCaret().length();
   }
}
