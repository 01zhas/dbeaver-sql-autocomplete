package dev.sqlghost;

import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;

/** #154: a driver that matches name patterns case-sensitively still finds a table typed in the other case. */
public final class CaseSensitiveNamesTest {
   public static void main(String[] args) throws Exception {
      var found = JdbcNames.load(metadata(), "", "APP", new SqlCompletionContext.Target(null, null, "rhub", null),
         JdbcNames.CONTAINS + "rhu");
      if (!found.names().equals(List.of("CRED_RHUB_REPORT")) || !found.complete())
         throw new AssertionError(found.names() + " " + found.complete());
   }

   private static DatabaseMetaData metadata() {
      return proxy(DatabaseMetaData.class, (method, args) -> switch (method) {
         case "getTables" -> rows(((String) args[2]).contains("RHU") ? "CRED_RHUB_REPORT" : null);
         case "supportsSchemasInTableDefinitions", "supportsMixedCaseIdentifiers" -> true;
         case "getDatabaseProductName" -> "StarRocks";
         case "getSearchStringEscape" -> "\\";
         case "getIdentifierQuoteString" -> "`";
         case "getSQLKeywords", "getExtraNameCharacters" -> "";
         default -> false;
      });
   }

   private static ResultSet rows(String name) {
      var left = new int[] {name == null ? 0 : 1};
      return proxy(ResultSet.class, (method, args) -> switch (method) {
         case "next" -> left[0]-- > 0;
         case "getString" -> Map.of("TABLE_NAME", name, "TABLE_SCHEM", "APP", "TABLE_CAT", "").get((String) args[0]);
         default -> null;
      });
   }

   private interface Call { Object apply(String method, Object[] args); }

   private static <T> T proxy(Class<T> type, Call call) {
      return type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
         (self, method, args) -> call.apply(method.getName(), args)));
   }
}
