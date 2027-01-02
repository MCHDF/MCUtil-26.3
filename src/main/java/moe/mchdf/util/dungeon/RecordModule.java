package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Records every dungeon entry in dungeon.db for the record site (MCHDF/rogemdong_opgg): who went in, how deep,
 * which bosses fell how fast, which power-ups and relics were taken, and how it ended for each player. The contract with
 * the site is the schema ({@link RecordStore}) and the value rules in the site's docs/plugin-integration.md.
 *
 * <p>Everything about the game is read here, on the main thread, and handed to the store's writer thread as
 * plain values. Practice runs are never recorded. Registered last, so the other modules have settled rewards
 * and states before it reads them.
 */
final class RecordModule implements DungeonModule, Services.Records {

    private static final NamespacedKey NICK = new NamespacedKey("mcutil", "nickname");
    /** Skins are only fetched from Mojang's texture server, and only this big. */
    private static final String SKIN_HOST = ".minecraft.net";
    private static final int MAX_SKIN_BYTES = 64 * 1024;
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G'};

    /** What the module keeps of one entry while it runs. Main thread only. */
    private static final class Entry {
        final RecordStore.EntryRef ref = new RecordStore.EntryRef();
        final Map<UUID, Integer> downs = new HashMap<>();
        final Map<UUID, Integer> seq = new HashMap<>();
        final Map<UUID, Integer> relicSeq = new HashMap<>();
        int maxDepth;
        boolean anyReturn;
        boolean anyDead;
        PlayerState.@Nullable Exit lastExit;
        /** The boss fight in progress, or null. */
        @Nullable Fight fight;
    }

    private record Fight(int depth, int run, int floor, String boss, boolean awakened, int partySize, long startedAt) {
    }

    private record Held(String family, int tier) {
    }

    private final DungeonApi api;
    private final RecordStore store;
    /** Keyed by the run itself: DungeonRun.id is a slot number and comes back for later entries. */
    private final Map<DungeonRun, Entry> entries = new IdentityHashMap<>();
    /** The weapon each player in the dungeon last equipped, read when they leave. Main thread only. */
    private final Map<UUID, Held> weapons = new HashMap<>();
    /** The skin URL last stored per player, so a skin is fetched only when it changed. */
    private final Map<UUID, String> skinUrls = new ConcurrentHashMap<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    /** Opens dungeon.db; throws if it cannot, and the dungeon then runs without records. */
    RecordModule(DungeonApi api) {
        this.api = api;
        this.store = new RecordStore(api.plugin());
        Services.records = this;
    }

    // ---- players ------------------------------------------------------------------------

    @Override
    public void onEnter(DungeonRun run, Player player, PlayerState state) {
        if (run.practice) {
            return;
        }
        String uuid = player.getUniqueId().toString();
        String name = player.getName();
        String nick = nickOf(player);
        long now = System.currentTimeMillis();
        store.submit("store a player", c -> RecordStore.exec(c, """
                INSERT INTO players (uuid, name, nick, last_seen) VALUES (?, ?, ?, ?)
                ON CONFLICT(uuid) DO UPDATE SET name = excluded.name, nick = excluded.nick, last_seen = excluded.last_seen""",
                uuid, name, nick, now));
        fetchSkin(player);
    }

    /** The /nick nickname as plain text, or null when there is none. */
    private static @Nullable String nickOf(Player player) {
        String raw = player.getPersistentDataContainer().get(NICK, PersistentDataType.STRING);
        if (raw == null) {
            return null;
        }
        String plain = PlainTextComponentSerializer.plainText().serialize(MiniMessage.miniMessage().deserialize(raw)).strip();
        return plain.isEmpty() ? null : plain;
    }

    /** Downloads the player's skin PNG off the main thread when its URL is new, for the site's faces. */
    private void fetchSkin(Player player) {
        URL url = player.getPlayerProfile().getTextures().getSkin();
        if (url == null) {
            return;
        }
        String address = url.toString();
        UUID id = player.getUniqueId();
        if (address.equals(skinUrls.get(id)) || !url.getHost().endsWith(SKIN_HOST)
                || !(url.getProtocol().equals("https") || url.getProtocol().equals("http"))) {
            return;
        }
        skinUrls.put(id, address);
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(10)).GET().build();
        } catch (IllegalArgumentException e) {
            return;
        }
        http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray()).whenComplete((response, error) -> {
            byte[] png = response == null ? null : response.body();
            if (error != null || response.statusCode() != 200 || png == null || png.length > MAX_SKIN_BYTES
                    || png.length < PNG.length || !Arrays.equals(png, 0, PNG.length, PNG, 0, PNG.length)) {
                skinUrls.remove(id, address); // Try again on the next entry.
                return;
            }
            store.submit("store a skin", c -> RecordStore.exec(c, "UPDATE players SET skin = ? WHERE uuid = ?",
                    png, id.toString()));
        });
    }

    // ---- the entry and its depth ----------------------------------------------------------

    @Override
    public void onFloorStart(DungeonRun run) {
        if (run.practice) {
            return;
        }
        Entry entry = entries.get(run);
        long now = System.currentTimeMillis();
        List<String> members = run.members.stream().map(UUID::toString).toList();
        if (entry == null) {
            entry = new Entry();
            entries.put(run, entry);
            RecordStore.EntryRef ref = entry.ref;
            int size = members.size();
            store.submit("start an entry", c -> {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO entries (started_at, party_size) VALUES (?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                    ps.setLong(1, now);
                    ps.setInt(2, size);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (keys.next()) {
                            ref.id = keys.getLong(1);
                        }
                    }
                }
                if (ref.id == 0) {
                    return;
                }
                for (String uuid : members) {
                    RecordStore.exec(c, "INSERT OR IGNORE INTO entry_players (entry_id, uuid) VALUES (?, ?)", ref.id, uuid);
                }
            });
        }
        entry.maxDepth = Math.max(entry.maxDepth, run.depth);
        RecordStore.EntryRef ref = entry.ref;
        int depth = run.depth;
        store.submit("record a floor", c -> {
            if (ref.id == 0) {
                return; // The entry's INSERT failed: nothing to attach to.
            }
            RecordStore.exec(c, "UPDATE entries SET max_depth = MAX(max_depth, ?) WHERE id = ?", depth, ref.id);
            for (String uuid : members) {
                RecordStore.exec(c, "UPDATE entry_players SET depth = MAX(depth, ?) WHERE entry_id = ? AND uuid = ?",
                        depth, ref.id, uuid);
            }
        });
    }

    @Override
    public void onRunStart(DungeonRun run) {
        Entry entry = entries.get(run);
        if (entry == null || run.run < 2) {
            return;
        }
        RecordStore.EntryRef ref = entry.ref;
        int cleared = run.run - 1;
        store.submit("record a run", c -> {
            if (ref.id != 0) {
                RecordStore.exec(c, "UPDATE entries SET runs_cleared = ? WHERE id = ?", cleared, ref.id);
            }
        });
    }

    // ---- boss fights ----------------------------------------------------------------------

    @Override
    public void onFightStart(DungeonRun run, Room room, List<Player> players) {
        Entry entry = entries.get(run);
        if (entry == null || room.type != RoomType.BOSS || Services.bossRoster == null) {
            return;
        }
        Services.BossInRoom boss = Services.bossRoster.inRoom(room);
        if (boss != null) {
            // A fight started again in the same room replaces the one in memory (same depth, same row).
            entry.fight = new Fight(run.depth, run.run, run.floor, boss.id(), boss.awakened(), players.size(),
                    System.currentTimeMillis());
        }
    }

    @Override
    public void onBossDefeated(DungeonRun run, Room room, List<Player> players) {
        Entry entry = entries.get(run);
        if (entry != null) {
            closeFight(entry, "kill");
        }
    }

    private void closeFight(Entry entry, String result) {
        Fight fight = entry.fight;
        if (fight == null) {
            return;
        }
        entry.fight = null;
        long duration = System.currentTimeMillis() - fight.startedAt();
        RecordStore.EntryRef ref = entry.ref;
        store.submit("record a boss fight", c -> {
            if (ref.id != 0) {
                RecordStore.exec(c, """
                        INSERT OR REPLACE INTO boss_fights (entry_id, depth, run, floor, boss, awakened, party_size, result,
                            started_at, duration_ms) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                        ref.id, fight.depth(), fight.run(), fight.floor(), fight.boss(), fight.awakened() ? 1 : 0,
                        fight.partySize(), result, fight.startedAt(), duration);
            }
        });
    }

    // ---- downs, power-ups and relics --------------------------------------------------------

    @Override
    public void onDown(DungeonRun run, Player player, PlayerState state) {
        Entry entry = entries.get(run);
        if (entry != null) {
            entry.downs.merge(player.getUniqueId(), 1, Integer::sum);
        }
    }

    @Override
    public void powerTaken(Player player, String powerId, String origin, Collection<String> combos) {
        try {
            DungeonRun run = api.run(player);
            Entry entry = run == null ? null : entries.get(run);
            if (entry == null) {
                return;
            }
            int seq = entry.seq.merge(player.getUniqueId(), 1, Integer::sum);
            RecordStore.EntryRef ref = entry.ref;
            String uuid = player.getUniqueId().toString();
            String joined = combos.isEmpty() ? null : String.join(",", combos);
            String source = sourceOf(origin);
            int depth = run.depth;
            long now = System.currentTimeMillis();
            store.submit("record a power-up", c -> {
                if (ref.id == 0) {
                    return;
                }
                RecordStore.exec(c, """
                        INSERT OR REPLACE INTO entry_powers (entry_id, uuid, seq, depth, power, source, picked_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?)""", ref.id, uuid, seq, depth, powerId, source, now);
                RecordStore.exec(c, "UPDATE entry_players SET combos = ? WHERE entry_id = ? AND uuid = ?",
                        joined, ref.id, uuid);
            });
        } catch (RuntimeException e) {
            // Called from inside a pick: a record that fails must not take the power-up with it.
            api.plugin().getLogger().log(Level.WARNING, "Dungeon: could not record a power-up", e);
        }
    }

    @Override
    public void weaponEquipped(Player player, String family, int tier) {
        weapons.put(player.getUniqueId(), new Held(family, tier));
    }

    @Override
    public void relicEquipped(Player player, String relicId) {
        try {
            DungeonRun run = api.run(player);
            Entry entry = run == null ? null : entries.get(run);
            if (entry == null) {
                return;
            }
            int seq = entry.relicSeq.merge(player.getUniqueId(), 1, Integer::sum);
            RecordStore.EntryRef ref = entry.ref;
            String uuid = player.getUniqueId().toString();
            // Not run.depth: that is already the next floor's while it is being built and the old pedestals still stand.
            int depth = entry.maxDepth;
            long now = System.currentTimeMillis();
            store.submit("record a relic", c -> {
                if (ref.id != 0) {
                    RecordStore.exec(c, """
                            INSERT OR REPLACE INTO entry_relics (entry_id, uuid, seq, depth, relic, picked_at)
                            VALUES (?, ?, ?, ?, ?, ?)""", ref.id, uuid, seq, depth, relicId, now);
                }
            });
        } catch (RuntimeException e) {
            // Called while the relic is handed over: a record that fails must not take the relic with it.
            api.plugin().getLogger().log(Level.WARNING, "Dungeon: could not record a relic", e);
        }
    }

    /** Where a power-up came from, by the key of the pick that gave it ("shop" when there was no pick). */
    static String sourceOf(String key) {
        if (key.startsWith("power:floor:")) {
            return "floor";
        }
        if (key.startsWith("power:run:")) {
            return "run";
        }
        if (key.startsWith("boss:")) {
            return "boss";
        }
        if (key.startsWith("treasure:")) {
            return "treasure";
        }
        if (key.startsWith("altar:")) {
            return "altar";
        }
        if (key.startsWith("secret:")) {
            return "secret";
        }
        if (key.equals("blessing")) {
            return "blessing";
        }
        // An origin not known here is stored as its first part; the site shows it as it is.
        return key.split(":", 2)[0];
    }

    // ---- leaving --------------------------------------------------------------------------

    @Override
    public void onLeave(DungeonRun run, Player player, PlayerState state) {
        // Taken out first so practice runs and unrecorded entries do not leave it behind.
        Held held = weapons.remove(player.getUniqueId());
        Entry entry = entries.get(run);
        if (entry == null) {
            return;
        }
        PlayerState.Exit exit = state.exit == null ? PlayerState.Exit.QUIT : state.exit;
        entry.lastExit = exit;
        entry.anyReturn |= exit == PlayerState.Exit.RETURN;
        entry.anyDead |= exit == PlayerState.Exit.DEAD;
        String result = switch (exit) {
            case RETURN -> "return";
            case DEAD -> "dead";
            case GAVE_UP -> "gave_up";
            case QUIT -> "quit";
        };
        // Not Services.weapons: the shop module has already forgotten the weapon by now (it answers a tier-1 sword).
        String weapon = held == null ? null : held.family();
        Integer tier = held == null ? null : held.tier();
        int runs = runsCleared(run);
        int downs = entry.downs.getOrDefault(player.getUniqueId(), 0);
        // Read after the core has added this exit's rewards (detach does that before onLeave).
        int seals = state.seals;
        int upperSeals = state.upperSeals;
        int feathers = state.feathers;
        String uuid = player.getUniqueId().toString();
        String weaponId = weapon == null || weapon.isEmpty() ? null : weapon;
        Integer weaponTier = weaponId == null ? null : tier;
        RecordStore.EntryRef ref = entry.ref;
        store.submit("record a player's exit", c -> {
            if (ref.id != 0) {
                RecordStore.exec(c, """
                        UPDATE entry_players SET result = ?, runs_cleared = ?, downs = ?, weapon = ?, weapon_tier = ?,
                            seals = ?, upper_seals = ?, feathers = ? WHERE entry_id = ? AND uuid = ?""",
                        result, runs, downs, weaponId, weaponTier, seals, upperSeals, feathers, ref.id, uuid);
            }
        });
    }

    @Override
    public void onRunEnd(DungeonRun run) {
        Entry entry = entries.remove(run);
        if (entry == null) {
            return;
        }
        closeFight(entry, entry.lastExit == PlayerState.Exit.DEAD ? "wipe" : "left");
        String outcome = entry.anyReturn ? "return" : entry.anyDead ? "wipe" : "abandon";
        int runs = runsCleared(run);
        int depth = entry.maxDepth;
        long now = System.currentTimeMillis();
        RecordStore.EntryRef ref = entry.ref;
        store.submit("end an entry", c -> {
            if (ref.id == 0) {
                return;
            }
            RecordStore.exec(c, "UPDATE entries SET ended_at = ?, outcome = ?, runs_cleared = ?, max_depth = ? WHERE id = ?",
                    now, outcome, runs, depth, ref.id);
            // Members the core dropped without an onLeave (offline or dead when a floor was ready).
            RecordStore.exec(c, "UPDATE entry_players SET result = 'quit' WHERE entry_id = ? AND result IS NULL", ref.id);
        });
    }

    private static int runsCleared(DungeonRun run) {
        return run.runCleared ? run.run : run.run - 1;
    }

    @Override
    public void shutdown() {
        if (Services.records == this) {
            Services.records = null;
        }
        store.close();
    }
}
