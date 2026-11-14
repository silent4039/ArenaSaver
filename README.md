# ArenaSaver

Paper 1.21.11+ plugin for PvP arenas made of **three nested squares**, each with its own rules,
plus a timed auto reset that restores the arena **without lagging the server**.

```
+-------------------------------+   Zone 3 (outer)  - PvP, place, break, auto reset
|  +-------------------------+  |
|  |  +-------------------+  |  |   Zone 2 (middle) - sword PvP only, no placing/breaking
|  |  |      Zone 1       |  |  |
|  |  |  (inner square)   |  |  |   Zone 1 (inner)  - PvP, place, break
|  |  +-------------------+  |  |
|  +-------------------------+  |
+-------------------------------+
```

Every zone covers the **full world height** (min Y → max Y). A position belongs to the innermost
zone that contains it. All rules are per-zone toggles in the panel, and the defaults live in `config.yml`.

## Setup

1. `/arenasaver create <name>` while standing in the arena's world
2. `/arenasaver wand`: left-click a corner (pos1), right-click the opposite corner (pos2)
3. Select the inner square → `/arenasaver setzone <name> 1` (or click the zone 1 wool in the panel)
4. Same for the middle square (zone 2) and outer square (zone 3)
5. Build or finish the arena, then `/arenasaver save <name>` (or **Save snapshot** in the panel)
6. `/arenasaver panel <name>` → set the auto reset time (default 10 minutes)

## Commands (permission `arenasaver.admin`)

| Command | What it does |
| --- | --- |
| `/arenasaver panel [arena]` | GUI: zones, per-zone rules, snapshot, auto reset on/off and time |
| `/arenasaver reset [arena\|all]` | Reset now (no name = the arena you're standing in) |
| `/arenasaver bypass` | Ops only: toggle placing/breaking in protected zones |
| `/arenasaver wand` | Selection wand |
| `/arenasaver create <name>` | New arena |
| `/arenasaver setzone <arena> <1\|2\|3>` | Set a zone from your wand selection |
| `/arenasaver save <arena>` | Save the current blocks as the reset state |
| `/arenasaver interval <arena> <minutes>` | Auto reset time |
| `/arenasaver toggle <arena>` | Auto reset on/off |
| `/arenasaver flag <arena> <zone> <pvp\|swords-only\|place\|break\|reset> <true\|false>` | Change a rule |
| `/arenasaver show <arena>` | Particle borders for 15s (green / yellow / red) |
| `/arenasaver info\|list\|delete\|reload` | Misc |

Zone rules apply to **everyone**, including ops and creative players. A server op can run
`/arenasaver bypass` to place and break anywhere in the arena; run it again to turn it off
(it also turns off on logout).

## How the lag-free reset works

1. **Snapshot**: chunks are loaded with Paper's async chunk API, copied as `ChunkSnapshot`s,
   then palette-compressed and gzipped on worker threads and stored in SQL (one row per chunk).
2. **Reset**: the snapshot is compared against the live world **on worker threads**; only blocks
   that actually changed are queued.
3. The queue is placed on the main thread under a strict time budget
   (`reset.max-ms-per-tick`, default 4 ms of the 50 ms tick), so TPS stays at 20 even on huge arenas.
4. Afterwards: dropped items, arrows, crystals, etc. are cleared, and players stuck in blocks are moved up.

Global countdown messages are broadcast before each auto reset (`reset.warnings`).

## Database

SQLite by default (`plugins/ArenaSaver/arenas.db`, nothing to set up). Switch `database.type` to `MYSQL`
to share arenas between servers. HikariCP is downloaded by Paper on first start (plugin.yml `libraries`).

Tables: `arenasaver_arenas`, `arenasaver_zones`, `arenasaver_snapshots`.

## Building

```
mvn package
```
Output: `target/ArenaSaver-1.0.0.jar`. GitHub Actions also builds it on every push (see the **Actions** tab → artifact).

## Notes

- Container contents (chests etc.) and sign text aren't saved, only block states.
- Changing a zone after saving? Save again so the snapshot covers the new area.
