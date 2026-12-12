package com.cuffcl.discordlink.storage;

import com.cuffcl.discordlink.config.Settings;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/** Connection pool and schema. Each schema step runs once and is recorded in {@code schema_version}. */
public final class Database implements AutoCloseable {

    /** Applied in order; index + 1 is the version a step brings the schema to. */
    private static final List<Migration> MIGRATIONS = List.of(
            Database::createTables,
            Database::addCodeOwnerIndex);

    @FunctionalInterface
    private interface Migration {
        void apply(Connection connection, boolean mysql) throws SQLException;
    }

    private final HikariDataSource dataSource;
    private final boolean mysql;

    private Database(HikariDataSource dataSource, boolean mysql) {
        this.dataSource = dataSource;
        this.mysql = mysql;
    }

    public static Database open(Settings.Database settings, Path dataFolder, Logger logger) throws SQLException {
        HikariConfig config = new HikariConfig();
        config.setPoolName("DiscordLink");
        if (settings.mysql()) {
            String properties = settings.properties().isEmpty() ? "" : settings.properties().replaceFirst("^\\?", "") + "&";
            config.setJdbcUrl("jdbc:mysql://" + settings.host() + ":" + settings.port() + "/" + settings.name()
                    + "?" + properties + "useSSL=" + settings.useSsl());
            config.setUsername(settings.username());
            config.setPassword(settings.password());
            config.setMaximumPoolSize(2);
        } else {
            config.setJdbcUrl("jdbc:sqlite:" + dataFolder.resolve(settings.sqliteFile()).toAbsolutePath());
            // SQLite allows one writer; a single connection avoids "database is locked"
            config.setMaximumPoolSize(1);
        }
        HikariDataSource dataSource = new HikariDataSource(config);
        Database database = new Database(dataSource, settings.mysql());
        try {
            int applied = database.migrate();
            if (applied > 0) {
                logger.info("Database schema updated to version " + MIGRATIONS.size());
            }
        } catch (SQLException | RuntimeException e) {
            dataSource.close();
            throw e;
        }
        return database;
    }

    public Connection connection() throws SQLException {
        return dataSource.getConnection();
    }

    public boolean mysql() {
        return mysql;
    }

    private int migrate() throws SQLException {
        try (Connection c = connection(); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS schema_version (version INTEGER NOT NULL)");
            int version = 0;
            try (ResultSet rs = st.executeQuery("SELECT MAX(version) FROM schema_version")) {
                if (rs.next()) {
                    version = rs.getInt(1);
                }
            }
            int applied = 0;
            for (int i = version; i < MIGRATIONS.size(); i++) {
                c.setAutoCommit(false);
                try {
                    MIGRATIONS.get(i).apply(c, mysql);
                    st.executeUpdate("INSERT INTO schema_version (version) VALUES (" + (i + 1) + ")");
                    c.commit();
                    applied++;
                } catch (SQLException e) {
                    c.rollback();
                    throw new SQLException("Database migration to version " + (i + 1) + " failed", e);
                } finally {
                    c.setAutoCommit(true);
                }
            }
            return applied;
        }
    }

    private static void createTables(Connection c, boolean mysql) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS linked_accounts (
                        minecraft_uuid VARCHAR(36) PRIMARY KEY,
                        minecraft_name VARCHAR(16) NOT NULL,
                        discord_id VARCHAR(32) NOT NULL UNIQUE,
                        linked_at BIGINT NOT NULL,
                        notifications_enabled BOOLEAN NOT NULL DEFAULT 1,
                        hide_usernames BOOLEAN NOT NULL DEFAULT 0
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS link_codes (
                        code VARCHAR(12) PRIMARY KEY,
                        minecraft_uuid VARCHAR(36) NOT NULL,
                        minecraft_name VARCHAR(16) NOT NULL,
                        created_at BIGINT NOT NULL,
                        expires_at BIGINT NOT NULL
                    )""");
        }
        // databases created by 1.0 before hide_usernames existed; the column is no longer used but kept
        if (!hasColumn(c, "linked_accounts", "hide_usernames")) {
            try (Statement st = c.createStatement()) {
                st.execute("ALTER TABLE linked_accounts ADD COLUMN hide_usernames BOOLEAN NOT NULL DEFAULT 0");
            }
        }
    }

    private static void addCodeOwnerIndex(Connection c, boolean mysql) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute(mysql
                    ? "CREATE INDEX link_codes_owner ON link_codes (minecraft_uuid)"
                    : "CREATE INDEX IF NOT EXISTS link_codes_owner ON link_codes (minecraft_uuid)");
        }
    }

    private static boolean hasColumn(Connection c, String table, String column) throws SQLException {
        DatabaseMetaData meta = c.getMetaData();
        for (String t : List.of(table, table.toUpperCase(Locale.ROOT))) {
            try (ResultSet rs = meta.getColumns(c.getCatalog(), null, t, null)) {
                while (rs.next()) {
                    if (column.equalsIgnoreCase(rs.getString("COLUMN_NAME"))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
