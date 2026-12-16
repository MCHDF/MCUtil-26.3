package moe.mchdf.util.dungeon;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * dungeon.db, which the record site (MCHDF/rogemdong_opgg) reads: written on one background thread, in order,
 * never read back. Built like {@link moe.mchdf.util.shop.ShopStore}.
 *
 * <p>The tables come from the resource {@code dungeon/records-schema.sql}, a verbatim copy of the site's
 * {@code src/main/resources/schema.sql}. Change both together.
 */
final class RecordStore {

    /** One piece of writing, run on the writer thread. */
    @FunctionalInterface
    interface Work {
        void run(Connection c) throws SQLException;
    }

    /** An entries row. Its id is set by the INSERT on the writer thread and only read there, by later work. */
    static final class EntryRef {
        long id;
    }

    private static final String SCHEMA = "/dungeon/records-schema.sql";

    private final Plugin plugin;
    private final HikariDataSource dataSource;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "MCUtil-RecordStore");
        thread.setDaemon(true);
        return thread;
    });

    RecordStore(Plugin plugin) {
        this.plugin = plugin;
        File folder = plugin.getDataFolder();
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IllegalStateException("Could not create " + folder);
        }
        HikariConfig config = new HikariConfig();
        config.setPoolName("MCUtil-Records");
        config.setDriverClassName("org.sqlite.JDBC");
        config.setJdbcUrl("jdbc:sqlite:" + new File(folder, "dungeon.db").getAbsolutePath());
        // SQLite allows one writer at a time; a single connection keeps writes from waiting on each other.
        config.setMaximumPoolSize(1);
        config.setConnectionInitSql("PRAGMA busy_timeout = 5000");
        dataSource = new HikariDataSource(config);
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            // WAL lets the site read while the plugin writes.
            s.execute("PRAGMA journal_mode = WAL");
            for (String sql : statements(schema())) {
                s.execute(sql);
            }
            migrate(c);
            closeDangling(c, System.currentTimeMillis());
        } catch (SQLException | IOException | RuntimeException e) {
            dataSource.close();
            throw new IllegalStateException("Could not set up dungeon.db", e);
        }
    }

    private String schema() throws IOException {
        try (InputStream in = RecordStore.class.getResourceAsStream(SCHEMA)) {
            if (in == null) {
                throw new IOException("Missing resource " + SCHEMA);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Splits a schema file into statements: "--" comments dropped, one statement per ";". */
    static java.util.List<String> statements(String sql) {
        java.util.List<String> out = new java.util.ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : sql.split("\n")) {
            int comment = line.indexOf("--");
            current.append(comment >= 0 ? line.substring(0, comment) : line).append('\n');
            if (line.contains(";")) {
                String statement = current.toString().trim();
                if (statement.endsWith(";")) {
                    statement = statement.substring(0, statement.length() - 1).trim();
                }
                if (!statement.isEmpty()) {
                    out.add(statement);
                }
                current.setLength(0);
            }
        }
        return out;
    }

    /** Brings a dungeon.db made before entry_players.combos existed up to date. */
    private static void migrate(Connection c) throws SQLException {
        Set<String> columns = new HashSet<>();
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("PRAGMA table_info(entry_players)")) {
            while (r.next()) {
                columns.add(r.getString("name"));
            }
        }
        if (!columns.contains("combos")) {
            try (Statement s = c.createStatement()) {
                s.execute("ALTER TABLE entry_players ADD COLUMN combos TEXT");
            }
        }
    }

    /** Entries never outlive a restart: whatever was still open when the server stopped is closed now. */
    private static void closeDangling(Connection c, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE entries SET ended_at = ?, outcome = 'abandon' WHERE ended_at IS NULL")) {
            ps.setLong(1, now);
            ps.executeUpdate();
        }
        try (Statement s = c.createStatement()) {
            s.executeUpdate("UPDATE entry_players SET result = 'quit' WHERE result IS NULL");
        }
    }

    /** Queues work for the writer thread. A failure is logged and never reaches the game. */
    void submit(String what, Work work) {
        try {
            writer.execute(() -> {
                try (Connection c = dataSource.getConnection()) {
                    work.run(c);
                } catch (SQLException | RuntimeException e) {
                    plugin.getLogger().log(Level.WARNING, "Failed to " + what + " in dungeon.db", e);
                }
            });
        } catch (RejectedExecutionException e) {
            // Closed already (the plugin is stopping): nothing more is written.
        }
    }

    /** Writes what is queued (waiting up to 10 seconds), then closes the file. */
    void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(10, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Gave up waiting for dungeon record writes to finish.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        dataSource.close();
    }

    /** Runs one statement with plain parameters (null becomes SQL NULL). */
    static void exec(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            ps.executeUpdate();
        }
    }
}
