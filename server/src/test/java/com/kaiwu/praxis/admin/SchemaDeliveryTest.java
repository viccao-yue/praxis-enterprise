package com.kaiwu.praxis.admin;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * {@code schema.sql} creates the H2 database used for local development and the packaged smoke;
 * deliveries are built from the PostgreSQL migrations. The two must describe the same schema:
 * columns, defaults, keys, foreign keys and indexes.
 */
class SchemaDeliveryTest {
    private static final String TABLES =
            "table_schema='public' and table_name<>'workdsh_schema_history'";

    /** Indexes created as such; each engine backs its constraints with indexes of its own. */
    private static final String POSTGRES_INDEXES =
            """
            select i.relname, t.relname,
                   (select string_agg(a.attname, ',' order by k.position)
                      from unnest(x.indkey::int2[]) with ordinality k(attnum, position)
                      join pg_attribute a on a.attrelid=t.oid and a.attnum=k.attnum),
                   x.indisunique
              from pg_index x
              join pg_class i on i.oid=x.indexrelid
              join pg_class t on t.oid=x.indrelid
              join pg_namespace n on n.oid=t.relnamespace
             where n.nspname='public' and t.relname<>'workdsh_schema_history'
               and not exists (select 1 from pg_constraint c where c.conindid=x.indexrelid)
            """;

    private static final String H2_INDEXES =
            """
            select i.index_name, i.table_name,
                   listagg(c.column_name, ',') within group (order by c.ordinal_position),
                   i.index_type_name like 'UNIQUE%'
              from information_schema.indexes i
              join information_schema.index_columns c
                on c.index_schema=i.index_schema and c.index_name=i.index_name
               and c.table_name=i.table_name
             where i.table_schema='public' and not i.is_generated
             group by i.index_name, i.table_name, i.index_type_name
            """;

    /** The schema as one line per column, constraint and index, in terms both engines share. */
    private static Map<String, String> describe(JdbcTemplate db, String indexes) {
        Map<String, String> schema = new TreeMap<>();
        db.query(
                "select table_name,column_name,data_type,character_maximum_length,is_nullable,column_default from information_schema.columns where "
                        + TABLES,
                rs -> {
                    String type = rs.getString(3).toLowerCase();
                    if (type.equals("timestamp")) type = "timestamp without time zone";
                    // H2 calls text a large object, or a varchar of its maximum length.
                    if (type.equals("character large object")) type = "text";
                    // H2 reports PostgreSQL bytea as binary varying.
                    if (type.equals("binary varying") || type.equals("varbinary")) type = "bytea";
                    if (type.equals("character varying")) {
                        long length = rs.getLong(4);
                        type = length >= 1_000_000_000 ? "text" : type + "(" + length + ")";
                    }
                    String value = rs.getString(6);
                    if (value != null) {
                        // PostgreSQL writes 'desktop'::character varying, and H2 writes TRUE.
                        value = value.replaceAll("::[a-z ]+$", "");
                        if (!value.startsWith("'")) value = value.toLowerCase();
                    }
                    schema.put(
                            "column " + rs.getString(1) + "." + rs.getString(2),
                            type
                                    + (rs.getString(5).equalsIgnoreCase("NO") ? " not null" : "")
                                    + (value == null ? "" : " default " + value));
                });

        // Constraint names differ between the engines; what they cover must not.
        Map<String, String> kinds = new TreeMap<>();
        Map<String, List<String>> columns = new TreeMap<>();
        db.query(
                "select c.constraint_name,c.constraint_type,k.table_name,k.column_name from information_schema.table_constraints c join information_schema.key_column_usage k on k.constraint_schema=c.constraint_schema and k.constraint_name=c.constraint_name and k.table_name=c.table_name where c.table_schema='public' and c.table_name<>'workdsh_schema_history' and c.constraint_type in ('PRIMARY KEY','UNIQUE','FOREIGN KEY') order by k.ordinal_position",
                rs -> {
                    String constraint = rs.getString(3) + " " + rs.getString(1);
                    kinds.put(constraint, rs.getString(2).toLowerCase() + " " + rs.getString(3));
                    columns.computeIfAbsent(constraint, name -> new ArrayList<>())
                            .add(rs.getString(4));
                });
        Map<String, String> references = new TreeMap<>();
        db.query(
                "select f.table_name,r.constraint_name,r.delete_rule,k.table_name,k.column_name from information_schema.referential_constraints r join information_schema.table_constraints f on f.constraint_schema=r.constraint_schema and f.constraint_name=r.constraint_name and f.constraint_type='FOREIGN KEY' join information_schema.key_column_usage k on k.constraint_schema=r.unique_constraint_schema and k.constraint_name=r.unique_constraint_name where r.constraint_schema='public' order by k.ordinal_position",
                rs -> {
                    // H2 reports the rule of a plain reference as RESTRICT, PostgreSQL NO ACTION.
                    String rule = rs.getString(3).replace("RESTRICT", "NO ACTION").toLowerCase();
                    String column = rs.getString(5);
                    references.merge(
                            rs.getString(1) + " " + rs.getString(2),
                            "on delete " + rule + " references " + rs.getString(4) + " " + column,
                            (target, more) -> target + "," + column);
                });
        kinds.forEach(
                (constraint, kind) ->
                        schema.merge(
                                kind + " " + columns.get(constraint),
                                references.getOrDefault(constraint, ""),
                                (first, again) -> first + " and " + again));

        db.query(
                indexes,
                rs -> {
                    schema.put(
                            "index " + rs.getString(1),
                            (rs.getBoolean(4) ? "unique " : "")
                                    + rs.getString(2)
                                    + " ["
                                    + rs.getString(3)
                                    + "]");
                });
        return schema;
    }

    @Test
    void developmentSchemaMatchesTheDeliveredMigrations() throws Exception {
        var development =
                new DriverManagerDataSource(
                        "jdbc:h2:mem:development-schema;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                        "sa",
                        "");
        try (var connection = development.getConnection()) {
            ScriptUtils.executeSqlScript(
                    connection, new FileSystemResource("src/main/resources/schema.sql"));
        }
        var database = PostgresTestDatabase.create();
        var delivered =
                new DriverManagerDataSource(database.url(), database.user(), database.password());

        var expected = describe(new JdbcTemplate(delivered), POSTGRES_INDEXES);
        for (String kind : List.of("column", "primary key", "unique", "foreign key", "index"))
            assertTrue(
                    expected.keySet().stream().anyMatch(line -> line.startsWith(kind + " ")),
                    "The delivered schema shows no " + kind + ": " + expected);
        assertTrue(expected.containsValue("character varying(16) not null default 'desktop'"));
        assertTrue(
                expected.keySet().stream()
                        .anyMatch(line -> line.startsWith("column organization_tooling_plugins.")));
        assertTrue(
                expected.keySet().stream()
                        .anyMatch(
                                line ->
                                        line.startsWith(
                                                "column organization_tooling_plugin_archives.")));
        assertTrue(
                expected.entrySet().stream()
                        .anyMatch(
                                line ->
                                        line.getKey()
                                                        .equals(
                                                                "column organization_tooling_plugin_archives.archive_bytes")
                                                && line.getValue().startsWith("bytea")));
        assertEquals(
                String.join("\n", lines(expected)),
                String.join("\n", lines(describe(new JdbcTemplate(development), H2_INDEXES))));
    }

    @Test
    void legacyCatalogRowsAreCopiedWhenTheOldTableIsStillPresent() throws Exception {
        var database = PostgresTestDatabase.create();
        var delivered =
                new DriverManagerDataSource(
                        database.url(),
                        System.getenv().getOrDefault("WORKDSH_TEST_POSTGRES_USER", "postgres"),
                        System.getenv().getOrDefault("WORKDSH_TEST_POSTGRES_PASSWORD", ""));
        var db = new JdbcTemplate(delivered);
        db.execute(
                "create table organization_tooling_catalog (organization_id varchar(128) primary key, revision bigint not null, catalog_json text not null)");
        db.update(
                "insert into organization_tooling_catalog values ('org', 4, ?)",
                "{\"mcps\":[{\"id\":\"files\"}],\"skills\":[{\"id\":\"review\"}]}");
        try (var connection = delivered.getConnection();
                var statement = connection.createStatement()) {
            statement.execute(
                    Files.readString(
                            Path.of(
                                    "../deploy/postgres/migrations/V015__copy_legacy_tooling_catalog.sql")));
        }
        assertEquals(
                "[{\"id\":\"files\"}]",
                db.queryForObject(
                        "select mcps_json from organization_tooling_mcp where organization_id='org'",
                        String.class));
        assertEquals(
                "[{\"id\":\"review\"}]",
                db.queryForObject(
                        "select skills_json from organization_tooling_skills where organization_id='org'",
                        String.class));
        assertEquals(
                0,
                db.queryForObject(
                        "select count(*) from information_schema.tables where table_name='organization_tooling_catalog'",
                        Integer.class));
    }

    private static List<String> lines(Map<String, String> schema) {
        return schema.entrySet().stream()
                .map(line -> line.getKey() + ": " + line.getValue())
                .toList();
    }
}
