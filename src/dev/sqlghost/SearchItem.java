package dev.sqlghost;

/**
 * One searchable entry. {@code key} identifies it across restarts (node URI, file path, command id, page id);
 * {@code detail} is the container path shown dimmed and also matched ("public.users" for column "id").
 */
public record SearchItem(Kind kind, String name, String detail, String key) {
   public enum Kind {
      TEMPLATE("Template", ':'), OBJECT("Database", '@'), SCRIPT("Script", '/'), EDITOR("Open", '/'), COMMAND("Command", '>'), SETTING("Setting", '?'), TEXT("Text", '#');
      public final String label;
      public final char prefix;
      Kind(String label, char prefix) { this.label = label; this.prefix = prefix; }
   }

   public SearchItem {
      detail = detail == null ? "" : detail;
   }

   /** Identity used by recents; stable across sessions. */
   public String id() {
      return kind.name() + '\t' + key;
   }
}
