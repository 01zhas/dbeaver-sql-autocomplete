package dev.sqlghost;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Names-only snapshot of one source (kind, name, detail, key per line, tab separated), so a connection that is not
 * connected yet is searchable right after DBeaver starts. Never contains data values or credentials; a damaged or
 * unreadable file is ignored and rebuilt from the live model.
 */
public final class SearchSnapshot {
   private SearchSnapshot() {}

   public static void save(Path file, List<SearchItem> items) throws IOException {
      Files.createDirectories(file.getParent());
      StringBuilder sb = new StringBuilder("v1\n");
      for (SearchItem i : items) {
         sb.append(i.kind().name()).append('\t').append(esc(i.name())).append('\t').append(esc(i.detail())).append('\t')
               .append(esc(i.key())).append('\n');
      }
      Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
      Files.write(tmp, sb.toString().getBytes(StandardCharsets.UTF_8));
      Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
   }

   public static List<SearchItem> load(Path file) {
      List<SearchItem> out = new ArrayList<>();
      try {
         List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
         if (lines.isEmpty() || !lines.get(0).equals("v1")) return List.of();
         for (int i = 1; i < lines.size(); i++) {
            String[] f = lines.get(i).split("\t", -1);
            if (f.length != 4) return List.of();
            out.add(new SearchItem(SearchItem.Kind.valueOf(f[0]), unesc(f[1]), unesc(f[2]), unesc(f[3])));
         }
         return out;
      } catch (IOException | RuntimeException e) {
         return List.of();
      }
   }

   private static String esc(String s) {
      return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r");
   }

   private static String unesc(String s) {
      if (s.indexOf('\\') < 0) return s;
      StringBuilder b = new StringBuilder();
      for (int i = 0; i < s.length(); i++) {
         char c = s.charAt(i);
         if (c == '\\' && i + 1 < s.length()) {
            char n = s.charAt(++i);
            b.append(n == 't' ? '\t' : n == 'n' ? '\n' : n == 'r' ? '\r' : n);
         } else b.append(c);
      }
      return b.toString();
   }
}
