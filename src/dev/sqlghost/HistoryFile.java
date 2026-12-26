package dev.sqlghost;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

final class HistoryFile {
   /**
    * Every entry {@link SqlHistory} keeps, at its longest: a line of 512 and a scope of 1024 characters, three bytes each
    * in UTF-8, a third more in Base64. A valid file is never refused, since that would lose the whole history.
    */
   static final int MAX_FILE_SIZE = SqlHistory.MAX_ENTRIES * ((SqlHistory.MAX_LINE_LENGTH + 1024) * 4 + 32);
   private final Path path;

   HistoryFile(Path var1) {
      this.path = var1;
   }

   List<SqlHistory.Learned> read() throws IOException {
      if (Files.isRegularFile(this.path) && Files.size(this.path) <= MAX_FILE_SIZE) {
         ArrayList var1 = new ArrayList();

         for (String var3 : Files.readAllLines(this.path)) {
            String[] var4 = var3.split("\t", -1);
            if (var4.length == 4) {
               try {
                  var1.add(new SqlHistory.Learned(decode(var4[0]), decode(var4[1]), Integer.parseInt(var4[2]), Integer.parseInt(var4[3]), true));
               } catch (IllegalArgumentException var6) {
               }
            }
         }

         return var1;
      } else {
         return List.of();
      }
   }

   void write(List<SqlHistory.Learned> entries) throws IOException {
      writeRows(path, entries.stream()
         .map(entry -> String.join("\t", encode(entry.connection()), encode(entry.line()),
            Integer.toString(entry.uses()), Integer.toString(entry.accepts())))
         .toList());
   }

   static void writeRows(Path path, List<String> rows) throws IOException {
      Files.createDirectories(path.getParent());
      Path temporary = path.getFileSystem().supportedFileAttributeViews().contains("posix")
         ? Files.createTempFile(path.getParent(), "sql-ghost-", ".tmp",
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
         : Files.createTempFile(path.getParent(), "sql-ghost-", ".tmp");
      try {
         Files.write(temporary, rows, StandardCharsets.UTF_8);
         try {
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (FileAlreadyExistsException | AtomicMoveNotSupportedException unsupported) {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(temporary);
      }
   }

   private static String encode(String var0) {
      return Base64.getEncoder().encodeToString(var0.getBytes(StandardCharsets.UTF_8));
   }

   private static String decode(String var0) {
      return new String(Base64.getDecoder().decode(var0), StandardCharsets.UTF_8);
   }
}
