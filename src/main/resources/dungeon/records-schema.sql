-- Dungeon records shared by the MCUtil plugin (writer) and mcutil-web (reader).
-- The plugin owns this file: it creates the tables, enables WAL and appends rows as runs happen.
-- Times are epoch milliseconds. Ids in TEXT columns are the plugin's own ids (BossType.id, WeaponFamily.id).

CREATE TABLE IF NOT EXISTS players (
    uuid      TEXT PRIMARY KEY,
    name      TEXT NOT NULL,          -- Minecraft name at last sight
    nick      TEXT,                   -- /nick as plain text, NULL when unset
    last_seen INTEGER NOT NULL,
    skin      BLOB                    -- the player's skin PNG (64x64 or legacy 64x32), NULL until known
);
CREATE INDEX IF NOT EXISTS players_name ON players (name COLLATE NOCASE);

-- One entry into the dungeon by a party (DungeonRun). Several runs (회차) can follow inside one entry.
CREATE TABLE IF NOT EXISTS entries (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    started_at   INTEGER NOT NULL,
    ended_at     INTEGER,             -- NULL while the party is still inside
    party_size   INTEGER NOT NULL,    -- players who entered
    outcome      TEXT,                -- return | wipe | abandon, NULL while inside
    runs_cleared INTEGER NOT NULL DEFAULT 0,
    max_depth    INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS entries_started ON entries (started_at);

-- Each player of an entry and how it ended for them.
CREATE TABLE IF NOT EXISTS entry_players (
    entry_id     INTEGER NOT NULL REFERENCES entries (id),
    uuid         TEXT    NOT NULL,
    result       TEXT,                -- return | dead | gave_up | quit, NULL while inside
    depth        INTEGER NOT NULL DEFAULT 0,  -- deepest depth D this player stood on
    runs_cleared INTEGER NOT NULL DEFAULT 0,
    downs        INTEGER NOT NULL DEFAULT 0,  -- times knocked down in a party
    weapon       TEXT,                -- WeaponFamily id held at the end
    weapon_tier  INTEGER,             -- 1..6
    seals        INTEGER NOT NULL DEFAULT 0,
    upper_seals  INTEGER NOT NULL DEFAULT 0,
    feathers     INTEGER NOT NULL DEFAULT 0,
    combos       TEXT,                -- PowerCombo names, lower case, comma-separated ("blood_storm,gale"), NULL for none
    PRIMARY KEY (entry_id, uuid)
);
CREATE INDEX IF NOT EXISTS entry_players_uuid ON entry_players (uuid);

-- Every floor boss fight that started, won or not.
CREATE TABLE IF NOT EXISTS boss_fights (
    entry_id    INTEGER NOT NULL REFERENCES entries (id),
    depth       INTEGER NOT NULL,
    run         INTEGER NOT NULL,
    floor       INTEGER NOT NULL,
    boss        TEXT    NOT NULL,     -- BossType id
    awakened    INTEGER NOT NULL DEFAULT 0,
    party_size  INTEGER NOT NULL,     -- players standing when the fight started
    result      TEXT    NOT NULL,     -- kill | wipe | left
    started_at  INTEGER NOT NULL,
    duration_ms INTEGER NOT NULL,
    PRIMARY KEY (entry_id, depth)
);
CREATE INDEX IF NOT EXISTS boss_fights_boss ON boss_fights (boss, result, duration_ms);

-- Every power-up a player took in an entry, in order. One row per stack: taking 날카로운 칼날 twice is two rows.
CREATE TABLE IF NOT EXISTS entry_powers (
    entry_id  INTEGER NOT NULL REFERENCES entries (id),
    uuid      TEXT    NOT NULL,
    seq       INTEGER NOT NULL,       -- 1, 2, 3, ... per player in the entry
    depth     INTEGER NOT NULL,       -- depth D the pick was taken on
    power     TEXT    NOT NULL,       -- PowerType id
    source    TEXT    NOT NULL,       -- floor | run | boss | treasure | altar | secret | blessing | shop
    picked_at INTEGER NOT NULL,
    PRIMARY KEY (entry_id, uuid, seq)
);
CREATE INDEX IF NOT EXISTS entry_powers_power ON entry_powers (power);

-- Every relic a player took into the off hand in an entry, in order. They carry one at a time, so the last row is the
-- one they ended with; a relic put back and taken again is a new row.
CREATE TABLE IF NOT EXISTS entry_relics (
    entry_id  INTEGER NOT NULL REFERENCES entries (id),
    uuid      TEXT    NOT NULL,
    seq       INTEGER NOT NULL,       -- 1, 2, 3, ... per player in the entry
    depth     INTEGER NOT NULL,       -- depth D it was taken on
    relic     TEXT    NOT NULL,       -- RelicType id
    picked_at INTEGER NOT NULL,
    PRIMARY KEY (entry_id, uuid, seq)
);
CREATE INDEX IF NOT EXISTS entry_relics_relic ON entry_relics (relic);
