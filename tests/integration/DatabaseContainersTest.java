package dev.sqlghost.qa;

import com.mysql.cj.jdbc.Driver;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

class DatabaseContainersTest {
   private static final int STARROCKS_PORT = 9030;
   private static final String STARROCKS_IMAGE =
      "starrocks/allin1-ubuntu:3.5.8@sha256:a734d91485b7b7187cadfefe7a9996b123b872332120a37888f05de684e0b198";

   @Test
   void isolatedDatabasesRunTheExistingJdbcSuites() throws Exception {
      boolean full = "full".equals(System.getenv("QA_INTEGRATION_SCOPE"));
      boolean localStarRocks = full && System.getenv().getOrDefault("STARROCKS_URL", "").isBlank();
      try (var postgres = new PostgreSQLContainer("postgres:16-alpine").withDatabaseName("sqlghost_test");
           var mysql = new MySQLContainer("mysql:8.2").withDatabaseName("sqlghost_test")
              .withCommand("--log-bin-trust-function-creators=1");
           var starRocks = localStarRocks ? new GenericContainer<>(DockerImageName.parse(STARROCKS_IMAGE))
              .withExposedPorts(STARROCKS_PORT).withStartupTimeout(Duration.ofMinutes(3)) : null) {
         Startables.deepStart(postgres, mysql).join();
         // The context suites create and drop their own catalogs, which the unprivileged default user may not do.
         var grant = mysql.execInContainer("mysql", "-uroot", "-p" + mysql.getPassword(), "-e",
            "GRANT ALL PRIVILEGES ON *.* TO '" + mysql.getUsername() + "'@'%'; FLUSH PRIVILEGES");
         if (grant.getExitCode() != 0) throw new IllegalStateException("MySQL grant failed: " + grant.getStderr());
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
         if (starRocks != null) configureStarRocks(starRocks, env);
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

   private static void configureStarRocks(GenericContainer<?> server, Map<String, String> env) throws Exception {
      server.start();
      for (int attempt = 0; attempt < 90; attempt++) {
         var status = server.execInContainer("mysql", "-N", "-P", "9030", "-h", "127.0.0.1", "-u", "root",
            "-e", "SHOW BACKENDS");
         boolean ready = status.getExitCode() == 0 && status.getStdout().lines().anyMatch(row -> {
            String[] fields = row.split("\t", -1);
            return fields.length > 8 && fields[8].equals("true");
         });
         if (ready) {
            var database = server.execInContainer("mysql", "-P", "9030", "-h", "127.0.0.1", "-u", "root",
               "-e", "CREATE DATABASE sqlghost_test");
            assertEquals(0, database.getExitCode(), database.getStderr());
            env.put("STARROCKS_URL", "jdbc:mysql://" + server.getHost() + ":" + server.getMappedPort(STARROCKS_PORT)
               + "/sqlghost_test?sslMode=DISABLED");
            env.put("STARROCKS_JDBC_JAR", driverJar(Driver.class));
            env.put("STARROCKS_USER", "root");
            env.put("STARROCKS_PASSWORD", "");
            return;
         }
         Thread.sleep(2000);
      }
      fail("StarRocks backend did not become ready");
   }

   private static String driverJar(Class<?> driver) throws Exception {
      return Path.of(driver.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
   }
}
