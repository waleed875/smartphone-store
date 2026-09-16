package com.smartphonestore.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class MigrationUpgradeTest {
    @Test void upgradesExistingV8SchemaToLatestWithoutReset() throws Exception {
        String baseUrl=System.getenv("TEST_DB_URL");
        String user=System.getenv().getOrDefault("TEST_DB_USERNAME","postgres");
        String password=System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres");
        String schema="qa_upgrade_"+UUID.randomUUID().toString().replace("-","");
        String url=baseUrl+(baseUrl.contains("?")?"&":"?")+"currentSchema="+schema;

        try(Connection c=DriverManager.getConnection(baseUrl,user,password); Statement s=c.createStatement()){
            s.execute("CREATE SCHEMA "+schema);
        }
        try {
            Flyway.configure().dataSource(url,user,password).locations("classpath:db/migration")
                    .target(MigrationVersion.fromVersion("8")).load().migrate();
            try(Connection c=DriverManager.getConnection(url,user,password); Statement s=c.createStatement()){
                s.execute("CREATE TABLE qa_marker(id integer primary key)");
                s.execute("INSERT INTO qa_marker(id) VALUES (1)");
            }

            Flyway full=Flyway.configure().dataSource(url,user,password).locations("classpath:db/migration").load();
            String expectedLatest=Arrays.stream(full.info().all())
                    .map(info->info.getVersion())
                    .filter(Objects::nonNull)
                    .max(Comparator.naturalOrder())
                    .orElseThrow()
                    .getVersion();
            full.migrate();

            try(Connection c=DriverManager.getConnection(url,user,password); Statement s=c.createStatement()){
                try(ResultSet rs=s.executeQuery("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1")){
                    assertTrue(rs.next());
                    assertEquals(expectedLatest,rs.getString(1));
                }
                try(ResultSet rs=s.executeQuery("SELECT count(*) FROM qa_marker")){
                    assertTrue(rs.next());
                    assertEquals(1,rs.getInt(1));
                }
                try(ResultSet rs=s.executeQuery("SELECT to_regclass('auth_login_attempts') IS NOT NULL")){
                    assertTrue(rs.next());
                    assertTrue(rs.getBoolean(1));
                }
                try(ResultSet rs=s.executeQuery("SELECT to_regclass('warranty_cases') IS NOT NULL")){
                    assertTrue(rs.next());
                    assertTrue(rs.getBoolean(1));
                }
                try(ResultSet rs=s.executeQuery("SELECT to_regclass('store_settings') IS NOT NULL")){
                    assertTrue(rs.next());
                    assertTrue(rs.getBoolean(1));
                }
                try(ResultSet rs=s.executeQuery("SELECT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=current_schema() AND table_name='store_settings' AND column_name='initial_setup_completed_at')")){
                    assertTrue(rs.next());
                    assertTrue(rs.getBoolean(1));
                }
                try(ResultSet rs=s.executeQuery("SELECT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=current_schema() AND table_name='product_variants' AND column_name='warranty_days')")){
                    assertTrue(rs.next());
                    assertTrue(rs.getBoolean(1));
                }
                try(ResultSet rs=s.executeQuery("SELECT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=current_schema() AND table_name='sale_items' AND column_name='warranty_until')")){
                    assertTrue(rs.next());
                    assertTrue(rs.getBoolean(1));
                }
            }
        } finally {
            try(Connection c=DriverManager.getConnection(baseUrl,user,password); Statement s=c.createStatement()){
                s.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");
            }
        }
    }
}
