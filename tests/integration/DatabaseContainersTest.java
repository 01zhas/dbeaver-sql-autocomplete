package dev.sqlghost.qa;

import com.mysql.cj.jdbc.Driver;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.lifecycle.Startables;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

class DatabaseContainersTest {
   @Test
   void isolatedPostgresAndMySqlRunTheExistingJdbcSuites() throws Exception {
      try (var postgres = new PostgreSQLContainer("postgres:16-alpine").withDatabaseName("sqlghost_test");
           var mysql = new MySQLContainer("mysql:8.2").withDatabaseName("sqlghost_test")) {
         Startables.deepStart(postgres, mysql).join();
         Path repo = Path.of(System.getProperty("qa.repo"));
         Path log = repo.resolve("build/qa-integration/jdbc.log");
         var command = new ProcessBuilder("bash", "test.sh", "integration")
            .directory(repo.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
         var env = command.environment();
         env.putIfAbsent("QA_INTEGRATION_SCOPE", "scheduled");
         env.put("POSTGRES_JAR", driverJar(org.postgresql.Driver.class));
         String postgresUrl = postgres.getJdbcUrl();
         env.put("POSTGRES_URL", postgresUrl + (postgresUrl.contains("?") ? "&" : "?")
            + "user=" + postgres.getUsername() + "&password=" + postgres.getPassword());
         env.put("MYSQL_JDBC_JAR", driverJar(Driver.class));
         env.put("MYSQL_URL", mysql.getJdbcUrl());
         env.put("MYSQL_USER", mysql.getUsername());
         env.put("MYSQL_PASSWORD", mysql.getPassword());
         var process = command.start();
         try {
            if (!process.waitFor(4, TimeUnit.MINUTES)) fail("JDBC regression exceeded four minutes");
            System.out.print(Files.readString(log));
            assertEquals(0, process.exitValue(), "Existing JDBC regression failed");
         } finally {
            if (process.isAlive()) process.destroyForcibly();
         }
      }
   }

   private static String driverJar(Class<?> driver) throws Exception {
      return Path.of(driver.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
   }
}
