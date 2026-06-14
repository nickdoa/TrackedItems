# TrackedItems

A polished **Paper 1.21.11** (Java 21) plugin that turns chosen items into a
**tracked item catalog**. Admins *mark* items as templates; the first time a
non-admin obtains a marked item it is assigned a **unique tracked number**,
prefixed onto its name, and listed in a paginated catalog GUI that shows who
originally unlocked it and who currently owns it.

---

## How it works

1. An admin holds an item and runs `/ti mark`. This only flags the item as a
   **template** (stored on the item via the PersistentDataContainer — *not* lore).
   It does **not** appear in the catalog yet.
2. When a **non-admin** player obtains that marked item (from a crate plugin,
   trade, drop, etc.) the plugin assigns it the next unique number, prefixes the
   item name with `&6&l[#<number>] `, and adds it to the catalog.
3. The catalog GUI (`/ti`) shows each tracked item with its original name & lore
   plus an appended block listing the original owner, current owner and the time
   since each obtained it. This appended info is **GUI-only** — it is never added
   to the real item.
4. Ownership is kept up to date from many angles (pickups, inventory clicks,
   drags, container closes, join, and a periodic scan).
5. If a player dies and a tracked item **actually drops**, a broadcast announces
   it with a **hoverable** item preview. If keepInventory / soulbound / another
   plugin keeps the item, nothing is broadcast.

---

## Commands

| Command          | Description                                        | Permission            |
|------------------|----------------------------------------------------|-----------------------|
| `/ti`            | Open the tracked items catalog GUI                 | `trackeditems.use`    |
| `/trackeditems`  | Alias of `/ti`                                     | `trackeditems.use`    |
| `/ti mark`       | Mark the held item as a tracked template           | `trackeditems.admin`  |
| `/ti unmark`     | Remove all tracked template/tracked data from item | `trackeditems.admin`  |
| `/ti reload`     | Reload `config.yml` and `messages.yml`             | `trackeditems.admin`  |
| `/ti about`      | Show plugin info and command help                  | *(none)*              |

## Permissions

| Permission           | Default | Description                                  |
|----------------------|---------|----------------------------------------------|
| `trackeditems.use`   | `true`  | Open the catalog GUI                          |
| `trackeditems.admin` | `op`    | Use `mark`, `unmark`, `reload`               |

---

## Configuration

Everything player-visible is configurable.

- **`config.yml`** — scan interval, ignore-admins toggle, GUI title/rows, filler
  pane, info book, next/previous arrows (material, slot, name, lore), the
  appended tracked-item GUI lore format, and the death broadcast format.
- **`messages.yml`** — all chat messages (supports a `{prefix}` placeholder).

Colour codes use the legacy `&` format and are translated automatically.
Run `/ti reload` after editing.

Key settings:

```yaml
settings:
  scan-interval: 30      # seconds between safety-net inventory scans
  ignore-admins: true    # admins obtaining marked items are ignored
```

---

## Building

This project ships a self-contained Gradle wrapper (`gradlew.bat`) that
downloads Gradle 8.14.3 on first use. Requires **JDK 21**.

```bat
gradlew.bat jar
```

The built plugin lands at:

```
build/libs/TrackedItems-1.0.0.jar
```

Drop that jar into your server's `plugins/` folder and restart.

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
