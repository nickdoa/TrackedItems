# TrackedItems

TrackedItems gives each marked item a unique number and lists it in a
paginated catalog. Players can open `/ti` to see who first obtained an item
and who owns it now.

## Server support

Use the same JAR on **Spigot, Paper, Purpur, and Folia**. All four were tested
on **Minecraft 1.21.11 with Java 21**. Put the JAR in `plugins/` and restart
the server. No extra plugins are required.

| Server | What to expect |
| --- | --- |
| Spigot | Pickups and inventory actions trigger tracking. Items placed directly into a slot by another plugin may wait until the next scan (30 seconds by default). Death messages show a text tooltip with the item name, visible enchantments, and lore. |
| Paper and Purpur | Slot changes also trigger tracking. Death messages use the native item preview, and the plugin checks the server's list of items kept on death. |
| Folia | The same Paper features work across regions. Each player's region handles inventory changes and catalog updates. Cleanup in other regions can take another tick. |

### Moving a catalog from Paper to Spigot

1. Stop the server and back up `plugins/TrackedItems/`, including `data.yml`.
2. If you used the older Paper-only JAR, install the new JAR on Paper first.
   Start the server, wait for TrackedItems to load, then shut it down normally.
   This saves a Spigot-readable preview alongside each original Paper snapshot.
3. Copy the updated plugin folder and JAR to Spigot on the same Minecraft
   version. Start the server and check the names, lore, and owners in `/ti`.

If you skip the conversion, Spigot keeps the old numbers and ownership records
but displays a paper icon for previews it cannot read. You can still run the
catalog through the new JAR on Paper to convert those previews.

---

## How it works

1. An admin holds an item and runs `/ti mark`. This only flags the item as a
   **template** (stored on the item via the PersistentDataContainer — *not* lore).
   It does **not** appear in the catalog yet.
2. When a **non-admin** player obtains that marked item (from a crate plugin,
   trade, drop, etc.) the plugin assigns it the next unique number, prefixes the
   item name with `&6&l[#<number>] `, and adds it to the catalog. A marked stack
   remains a template until split into single items. Each single item gets its own number.
3. The catalog GUI (`/ti`) shows each tracked item with its original name & lore
   plus an appended block listing the original owner, current owner and the time
   since each obtained it. This appended info is **GUI-only** — it is never added
   to the real item.
4. The plugin checks ownership on inventory changes, pickups, container closes,
   login, and periodic scans. Multiple events in one tick share a player scan
   and catalog changes are saved in batches.
5. A death broadcast includes a hoverable preview for each tracked drop.
   The plugin skips deaths with `keepInventory` and items removed from the
   event's drop list.

---

## Commands

| Command          | Description                                        | Permission            |
|------------------|----------------------------------------------------|-----------------------|
| `/ti`            | Open the tracked items catalog GUI                 | `trackeditems.use`    |
| `/trackeditems`  | Alias of `/ti`                                     | `trackeditems.use`    |
| `/ti mark`       | Mark the held item as a tracked template           | `trackeditems.admin`  |
| `/ti unmark`     | Clear the held template or remove the held item's number and catalog record | `trackeditems.admin` |
| `/ti remove <player> <id>` | Remove a record by current owner and number. Use `-` for an unowned item. Tab completion lists valid owners and IDs. | `trackeditems.admin` |
| `/ti reset [confirm]` | Clear all catalog records. The next number stays unique. | `trackeditems.admin` |
| `/ti reload`     | Reload `config.yml` and `messages.yml`             | `trackeditems.admin`  |
| `/ti about`      | Show plugin info and command help                  | *(none)*              |

For example, `/ti remove Alex #12` works only if Alex currently owns item 12.
If the item has been dropped and has no owner, use `/ti remove - 12`.
Removal and reset clean items held by online players. Copies in containers or
offline inventories can still show their old numbers, but those numbers stay
retired and cannot claim new records.

## Permissions

| Permission           | Default | Description                                  |
|----------------------|---------|----------------------------------------------|
| `trackeditems.use`   | `true`  | Open the catalog GUI                          |
| `trackeditems.admin` | `op`    | Use `mark`, `unmark`, `remove`, `reset`, `reload` |

---

## Configuration

- **`config.yml`** — scan interval, ignore-admins toggle, GUI title/rows, filler
  pane, info book, next/previous arrows (material, slot, name, lore), the
  appended tracked-item GUI lore format, and the death broadcast format.
- **`messages.yml`** — all chat messages (supports a `{prefix}` placeholder).

Colour codes use the legacy `&` format and are translated automatically.
Run `/ti reload` after editing. A successful reload closes open catalogs.
The GUI uses 2–6 rows, with navigation controls in distinct slots on the last
row. If either settings file contains invalid YAML, reload keeps the active settings.

Keep `data.yml` with the server backups. If the plugin cannot load this file
or finds invalid record IDs or owner UUIDs, it stops loading to protect the
catalog. Correct the file or restore a backup before restarting.

The default scan settings are shown below.

```yaml
settings:
  scan-interval: 30      # seconds between safety-net inventory scans
  ignore-admins: true    # admins obtaining marked items are ignored
```

---

## Building

Use **JDK 21**. The Gradle wrapper downloads Gradle 8.14.3 on first use.
Shared code and tests compile against Spigot. The build compiles the
Paper-specific classes in `src/paper/java` separately and includes them in
the same JAR.

```bat
gradlew.bat build
```

The build runs the regression tests and writes the plugin to

```
build/libs/TrackedItems-1.0.0.jar
```

---

## In-game testing

1. As an admin, hold any item and run `/ti mark`.
2. Give the item to a **non-admin** player (or have them pull it from a crate).
3. Confirm the item name gains a `&6&l[#N] ` prefix.
4. Run `/ti` and confirm the item appears in the catalog.
5. Confirm the original owner and current owner display correctly.
6. Transfer the item to another player and re-open `/ti`; the current owner
   should update (with `time since obtained`).
7. Kill the player and confirm the broadcast appears **only** if the item
   actually drops (test once with keepInventory on and once off).
8. Hover the item name in the broadcast to confirm the item preview.
9. Edit `config.yml`/`messages.yml` and run `/ti reload` to confirm a clean
   reload.
10. On Folia, have two players in distant regions receive marked items at
    the same time. Check that the numbers differ, then remove one item from
    the other region with `/ti remove <owner> <id>`. Confirm that only the
    selected item loses its prefix and that the other survives a restart.
