package moe.mchdf.util.shop;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Stores shops, their trades and weekly trade counts in a local SQLite file (shops.db) through HikariCP.
 *
 * Everything is read once at startup; after that the in-memory shops are the source of truth and
 * each change is written on a single background thread, in order, so the server never waits on disk.
 * Items are kept as Paper's item bytes, which upgrade themselves across Minecraft versions.
 */
final class ShopStore {

    private static final String[] SCHEMA = {
            """
            CREATE TABLE IF NOT EXISTS shops (
                id       TEXT PRIMARY KEY,
                name     TEXT NOT NULL,
                icon     BLOB NOT NULL,
                world    TEXT NOT NULL,
                x        REAL NOT NULL,
                y        REAL NOT NULL,
                z        REAL NOT NULL,
                yaw      REAL NOT NULL,
                pitch      REAL NOT NULL,
                npc        TEXT,
                skin_owner TEXT,
                skin_name  TEXT,
                created    INTEGER NOT NULL
            )""",
            """
            CREATE TABLE IF NOT EXISTS trades (
                id           TEXT PRIMARY KEY,
                shop_id      TEXT NOT NULL,
                position     INTEGER NOT NULL,
                result       BLOB NOT NULL,
                first        BLOB NOT NULL,
                second       BLOB,
                weekly_limit INTEGER NOT NULL
            )""",
            "CREATE INDEX IF NOT EXISTS trades_shop ON trades (shop_id, position)",
            """
            CREATE TABLE IF NOT EXISTS trade_usage (
                week     TEXT NOT NULL,
                player   TEXT NOT NULL,
                trade_id TEXT NOT NULL,
                count    INTEGER NOT NULL,
                PRIMARY KEY (week, player, trade_id)
            )""",
    };

    @FunctionalInterface
    private interface Work {
        void run(Connection connection) throws SQLException;
    }

    private final Plugin plugin;
    private final HikariDataSource dataSource;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "MCUtil-ShopStore");
        thread.setDaemon(true);
        return thread;
    });

    ShopStore(Plugin plugin) {
        this.plugin = plugin;
        File folder = plugin.getDataFolder();
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IllegalStateException("Could not create " + folder);
        }
        HikariConfig config = new HikariConfig();
        config.setPoolName("MCUtil-Shops");
        config.setDriverClassName("org.sqlite.JDBC");
        config.setJdbcUrl("jdbc:sqlite:" + new File(folder, "shops.db").getAbsolutePath());
        // SQLite allows one writer at a time; a single connection keeps writes from waiting on each other.
        config.setMaximumPoolSize(1);
        config.setConnectionInitSql("PRAGMA busy_timeout = 5000");
        dataSource = new HikariDataSource(config);
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("PRAGMA journal_mode = WAL");
            for (String sql : SCHEMA) {
                s.execute(sql);
            }
            migrate(c);
        } catch (SQLException e) {
            dataSource.close();
            throw new IllegalStateException("Could not set up shops.db", e);
        }
    }

    /** Brings a shops.db from the villager version (column "villager", no skins) up to date. */
    private static void migrate(Connection c) throws SQLException {
        Set<String> columns = new HashSet<>();
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("PRAGMA table_info(shops)")) {
            while (r.next()) {
                columns.add(r.getString("name"));
            }
        }
        try (Statement s = c.createStatement()) {
            if (columns.contains("villager") && !columns.contains("npc")) {
                s.execute("ALTER TABLE shops RENAME COLUMN villager TO npc");
            }
            if (!columns.contains("skin_owner")) {
                s.execute("ALTER TABLE shops ADD COLUMN skin_owner TEXT");
            }
            if (!columns.contains("skin_name")) {
                s.execute("ALTER TABLE shops ADD COLUMN skin_name TEXT");
            }
        }
    }

    // ---- reads (startup) -------------------------------------------------------------

    /** Every shop with its trades, oldest shop first. Shops in a world that isn't loaded are skipped. */
    Map<String, Shop> loadShops() throws SQLException {
        Map<String, List<Trade>> trades = new HashMap<>();
        Map<String, Shop> shops = new LinkedHashMap<>();
        try (Connection c = dataSource.getConnection()) {
            try (Statement s = c.createStatement();
                 ResultSet r = s.executeQuery(
                         "SELECT id, shop_id, result, first, second, weekly_limit FROM trades ORDER BY shop_id, position")) {
                while (r.next()) {
                    byte[] second = r.getBytes("second");
                    trades.computeIfAbsent(r.getString("shop_id"), k -> new ArrayList<>()).add(new Trade(
                            UUID.fromString(r.getString("id")),
                            ItemStack.deserializeBytes(r.getBytes("result")),
                            ItemStack.deserializeBytes(r.getBytes("first")),
                            second == null ? null : ItemStack.deserializeBytes(second),
                            r.getInt("weekly_limit")));
                }
            }
            try (Statement s = c.createStatement();
                 ResultSet r = s.executeQuery("SELECT * FROM shops ORDER BY created")) {
                while (r.next()) {
                    String id = r.getString("id");
                    World world = Bukkit.getWorld(UUID.fromString(r.getString("world")));
                    if (world == null) {
                        plugin.getLogger().warning("Skipped shop " + r.getString("name") + ": its world is not loaded.");
                        continue;
                    }
                    Location location = new Location(world, r.getDouble("x"), r.getDouble("y"), r.getDouble("z"),
                            r.getFloat("yaw"), r.getFloat("pitch"));
                    String npc = r.getString("npc");
                    String skinOwner = r.getString("skin_owner");
                    Shop.Skin skin = skinOwner == null ? null
                            : new Shop.Skin(UUID.fromString(skinOwner), r.getString("skin_name"));
                    shops.put(id, new Shop(id, r.getString("name"), ItemStack.deserializeBytes(r.getBytes("icon")),
                            location, npc == null ? null : UUID.fromString(npc), skin,
                            trades.getOrDefault(id, List.of())));
                }
            }
        }
        return shops;
    }

    /** This week's counts per player and trade. Counts from earlier weeks are deleted. */
    Map<UUID, Map<UUID, Integer>> loadUsage(String week) throws SQLException {
        Map<UUID, Map<UUID, Integer>> usage = new HashMap<>();
        try (Connection c = dataSource.getConnection()) {
            try (PreparedStatement p = c.prepareStatement("DELETE FROM trade_usage WHERE week <> ?")) {
                p.setString(1, week);
                p.executeUpdate();
            }
            try (PreparedStatement p = c.prepareStatement(
                    "SELECT player, trade_id, count FROM trade_usage WHERE week = ?")) {
                p.setString(1, week);
                try (ResultSet r = p.executeQuery()) {
                    while (r.next()) {
                        usage.computeIfAbsent(UUID.fromString(r.getString("player")), k -> new HashMap<>())
                                .put(UUID.fromString(r.getString("trade_id")), r.getInt("count"));
                    }
                }
            }
        }
        return usage;
    }

    // ---- writes (background) ---------------------------------------------------------

    /** Writes the shop's own fields (not its trades). */
    void saveShop(Shop shop) {
        // Snapshot on the main thread so the write sees the shop as it is now.
        String id = shop.id();
        String name = shop.name();
        byte[] icon = shop.icon().serializeAsBytes();
        Location loc = shop.location();
        String world = loc.getWorld().getUID().toString();
        String npc = shop.npcId() == null ? null : shop.npcId().toString();
        Shop.Skin skin = shop.skin();
        long created = System.currentTimeMillis();
        submit("save shop " + name, c -> {
            try (PreparedStatement p = c.prepareStatement("""
                    INSERT INTO shops (id, name, icon, world, x, y, z, yaw, pitch, npc, skin_owner, skin_name, created)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET name = excluded.name, icon = excluded.icon,
                        world = excluded.world, x = excluded.x, y = excluded.y, z = excluded.z,
                        yaw = excluded.yaw, pitch = excluded.pitch, npc = excluded.npc,
                        skin_owner = excluded.skin_owner, skin_name = excluded.skin_name""")) {
                p.setString(1, id);
                p.setString(2, name);
                p.setBytes(3, icon);
                p.setString(4, world);
                p.setDouble(5, loc.getX());
                p.setDouble(6, loc.getY());
                p.setDouble(7, loc.getZ());
                p.setFloat(8, loc.getYaw());
                p.setFloat(9, loc.getPitch());
                p.setString(10, npc);
                p.setString(11, skin == null ? null : skin.owner().toString());
                p.setString(12, skin == null ? null : skin.name());
                p.setLong(13, created);
                p.executeUpdate();
            }
        });
    }

    /** Replaces all of the shop's trades with {@code trades}, in that order. */
    void saveTrades(Shop shop, List<Trade> trades) {
        String shopId = shop.id();
        List<byte[][]> items = new ArrayList<>();
        for (Trade t : trades) {
            items.add(new byte[][]{t.result().serializeAsBytes(), t.first().serializeAsBytes(),
                    t.second() == null ? null : t.second().serializeAsBytes()});
        }
        submit("save trades of " + shop.name(), c -> inTransaction(c, () -> {
            try (PreparedStatement p = c.prepareStatement("DELETE FROM trades WHERE shop_id = ?")) {
                p.setString(1, shopId);
                p.executeUpdate();
            }
            try (PreparedStatement p = c.prepareStatement("""
                    INSERT INTO trades (id, shop_id, position, result, first, second, weekly_limit)
                    VALUES (?, ?, ?, ?, ?, ?, ?)""")) {
                for (int i = 0; i < trades.size(); i++) {
                    p.setString(1, trades.get(i).id().toString());
                    p.setString(2, shopId);
                    p.setInt(3, i);
                    p.setBytes(4, items.get(i)[0]);
                    p.setBytes(5, items.get(i)[1]);
                    p.setBytes(6, items.get(i)[2]);
                    p.setInt(7, trades.get(i).weeklyLimit());
                    p.addBatch();
                }
                p.executeBatch();
            }
        }));
    }

    void deleteShop(Shop shop) {
        String id = shop.id();
        submit("delete shop " + shop.name(), c -> inTransaction(c, () -> {
            try (PreparedStatement p = c.prepareStatement(
                    "DELETE FROM trade_usage WHERE trade_id IN (SELECT id FROM trades WHERE shop_id = ?)")) {
                p.setString(1, id);
                p.executeUpdate();
            }
            for (String sql : new String[]{"DELETE FROM trades WHERE shop_id = ?", "DELETE FROM shops WHERE id = ?"}) {
                try (PreparedStatement p = c.prepareStatement(sql)) {
                    p.setString(1, id);
                    p.executeUpdate();
                }
            }
        }));
    }

    /** Adds one to the player's count for the trade this week. */
    void addUse(String week, UUID player, UUID trade) {
        submit("count trade", c -> {
            try (PreparedStatement p = c.prepareStatement("""
                    INSERT INTO trade_usage (week, player, trade_id, count) VALUES (?, ?, ?, 1)
                    ON CONFLICT (week, player, trade_id) DO UPDATE SET count = count + 1""")) {
                p.setString(1, week);
                p.setString(2, player.toString());
                p.setString(3, trade.toString());
                p.executeUpdate();
            }
        });
    }

    void clearUsageBefore(String week) {
        submit("clear old trade counts", c -> {
            try (PreparedStatement p = c.prepareStatement("DELETE FROM trade_usage WHERE week <> ?")) {
                p.setString(1, week);
                p.executeUpdate();
            }
        });
    }

    /** Finishes the queued writes, then closes the database. */
    void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(10, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Gave up waiting for shop writes to finish.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        dataSource.close();
    }

    private void submit(String what, Work work) {
        writer.execute(() -> {
            try (Connection c = dataSource.getConnection()) {
                work.run(c);
            } catch (SQLException e) {
                plugin.getLogger().log(Level.SEVERE, "Failed to " + what + " in shops.db", e);
            }
        });
    }

    @FunctionalInterface
    private interface Body {
        void run() throws SQLException;
    }

    private static void inTransaction(Connection c, Body body) throws SQLException {
        c.setAutoCommit(false);
        try {
            body.run();
            c.commit();
        } catch (SQLException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
        }
    }
}
