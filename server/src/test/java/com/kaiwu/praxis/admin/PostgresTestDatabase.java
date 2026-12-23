package com.kaiwu.praxis.admin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Gives a test its own PostgreSQL database built the way a delivery is: the maintenance account
 * applies {@code deploy/postgres/migrations} and {@code runtime-grants.sql}, and the application
 * connects as the restricted {@code workdsh_app} role.
 *
 * <p>The server is a dedicated test instance named by {@code WORKDSH_TEST_POSTGRES_URL} (a JDBC URL
 * of any database on it), {@code WORKDSH_TEST_POSTGRES_USER} and {@code
 * WORKDSH_TEST_POSTGRES_PASSWORD}. {@code scripts/test-server.py} starts one and runs Maven against
 * it. The account must be able to create databases and roles; the password of {@code workdsh_app}
 * on that server is reset.
 */
public final class PostgresTestDatabase
        implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    private static final Path DEPLOY = Path.of("../deploy/postgres");
    private static final String APP_ROLE = "workdsh_app";
    private static final String APP_PASSWORD = "workdsh-test-app-role";
    private static final Set<String> CREATED = ConcurrentHashMap.newKeySet();

    static {
        Runtime.getRuntime()
                .addShutdownHook(new Thread(() -> CREATED.forEach(PostgresTestDatabase::drop)));
    }

    /** Connection settings of the application role for one test database. */
    public record Database(String name, String url, String user, String password) {}

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        var database = create();
        TestPropertyValues.of(
                        "JDBC_URL=" + database.url(),
                        "JDBC_USER=" + database.user(),
                        "JDBC_PASSWORD=" + database.password())
                .applyTo(context);
    }

    public static Database create() {
        String name = "workdsh_test_" + UUID.randomUUID().toString().replace("-", "");
        try {
            try (var connection = maintenance(null);
                    var statement = connection.createStatement()) {
                statement.execute("create database " + name);
            }
            CREATED.add(name);
            try (var connection = maintenance(name);
                    var statement = connection.createStatement()) {
                statement.execute(
                        "create table public.workdsh_schema_history (version integer primary key, filename text not null, sha256 varchar(64) not null, installed_at timestamptz not null default now())");
                try (var files = Files.list(DEPLOY.resolve("migrations"))) {
                    for (var file :
                            files.filter(
                                            f ->
                                                    f.getFileName()
                                                            .toString()
                                                            .matches("V\\d{3}__.*\\.sql"))
                                    .sorted()
                                    .toList()) {
                        statement.execute(Files.readString(file));
                        try (var history =
                                connection.prepareStatement(
                                        "insert into public.workdsh_schema_history(version,filename,sha256) values (?,?,?)")) {
                            String filename = file.getFileName().toString();
                            history.setInt(1, Integer.parseInt(filename.substring(1, 4)));
                            history.setString(2, filename);
                            history.setString(
                                    3,
                                    HexFormat.of()
                                            .formatHex(
                                                    MessageDigest.getInstance("SHA-256")
                                                            .digest(Files.readAllBytes(file))));
                            history.executeUpdate();
                        }
                    }
                }
                statement.execute(
                        "do $$ begin if not exists (select from pg_roles where rolname='"
                                + APP_ROLE
                                + "') then create role "
                                + APP_ROLE
                                + " login nosuperuser nocreatedb nocreaterole; end if; end $$");
                statement.execute(
                        "alter role " + APP_ROLE + " with password '" + APP_PASSWORD + "'");
                statement.execute(Files.readString(DEPLOY.resolve("runtime-grants.sql")));
            }
            return new Database(name, url(name), APP_ROLE, APP_PASSWORD);
        } catch (Exception failure) {
            throw new IllegalStateException(
                    "Could not prepare PostgreSQL test database " + name, failure);
        }
    }

    public static void drop(String name) {
        try (var connection = maintenance(null);
                var statement = connection.createStatement()) {
            statement.execute("drop database if exists " + name + " with (force)");
            CREATED.remove(name);
        } catch (Exception failure) {
            throw new IllegalStateException(
                    "Could not drop PostgreSQL test database " + name, failure);
        }
    }

    /** Opens a maintenance connection to {@code database}, or to the configured one when null. */
    private static Connection maintenance(String database) throws Exception {
        return DriverManager.getConnection(
                database == null ? configuredUrl() : url(database),
                System.getenv().getOrDefault("WORKDSH_TEST_POSTGRES_USER", "postgres"),
                System.getenv().getOrDefault("WORKDSH_TEST_POSTGRES_PASSWORD", ""));
    }

    private static String url(String database) {
        String configured = configuredUrl();
        int query = configured.indexOf('?');
        String base = query < 0 ? configured : configured.substring(0, query);
        return base.substring(0, base.lastIndexOf('/') + 1)
                + database
                + (query < 0 ? "" : configured.substring(query));
    }

    private static String configuredUrl() {
        String url = System.getenv("WORKDSH_TEST_POSTGRES_URL");
        if (url == null || !url.startsWith("jdbc:postgresql://")) {
            throw new IllegalStateException(
                    "Backend tests need a PostgreSQL test server: run `python3 scripts/test-server.py`, or set WORKDSH_TEST_POSTGRES_URL (jdbc:postgresql://host:port/postgres), WORKDSH_TEST_POSTGRES_USER and WORKDSH_TEST_POSTGRES_PASSWORD");
        }
        return url;
    }
}
