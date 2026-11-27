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
   private static final int MAX_FILE_SIZE = 2000000;
   private final Path path;

   HistoryFile(Path var1) {
      this.path = var1;
   }

   List<SqlHistory.Learned> read() throws IOException {
      if (Files.isRegularFile(this.path) && Files.size(this.path) <= 2000000L) {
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

   void write(List<SqlHistory.Learned> var1) throws IOException {
      Files.createDirectories(this.path.getParent());
      Path var2 = this.path.getFileSystem().supportedFileAttributeViews().contains("posix")
         ? Files.createTempFile(this.path.getParent(), "sql-ghost-", ".tmp", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
         : Files.createTempFile(this.path.getParent(), "sql-ghost-", ".tmp");

      try {
         List var3 = var1.stream()
            .map(var0 -> String.join("\t", encode(var0.connection()), encode(var0.line()), Integer.toString(var0.uses()), Integer.toString(var0.accepts())))
            .toList();
         Files.write(var2, var3);

         try {
            Files.move(var2, this.path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (FileAlreadyExistsException | AtomicMoveNotSupportedException var8) {
            Files.move(var2, this.path, StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(var2);
      }
   }

   private static String encode(String var0) {
      return Base64.getEncoder().encodeToString(var0.getBytes(StandardCharsets.UTF_8));
   }

   private static String decode(String var0) {
      return new String(Base64.getDecoder().decode(var0), StandardCharsets.UTF_8);
   }
}
