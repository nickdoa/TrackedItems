[![TrackedItems — Give your rarest items a history](docs/images/tracked-items.jpg)](https://www.spigotmc.org/resources/tracked-items-track-legendary-items-across-your-server.141458/)

<p align="center">
  <em>For Factions, Survival, Lifesteal, Prison, and competitive PvP servers.</em>
</p>

<p align="center">
  <a href="https://www.spigotmc.org/resources/tracked-items-track-legendary-items-across-your-server.141458/"><strong>Download on SpigotMC</strong></a>
  &nbsp; · &nbsp; <a href="src/main/resources/config.yml">Configuration</a>
  &nbsp; · &nbsp; <a href="src/main/resources/guis.yml">Catalog</a>
  &nbsp; · &nbsp; <a href="src/main/resources/messages.yml">Messages</a>
  &nbsp; · &nbsp; <a href="docs/integrations.md">Integrations</a>
</p>

![Every item has a story. A numbered sword in the catalog shows its first and current owners alongside the original enchantments.](docs/images/item-story.png)

<details>
<summary><strong>Preview the in-game catalog</strong></summary>

![The Tracked Items menu with navigation arrows and the information book](docs/images/catalog-preview.png)

</details>

## ![Features](docs/images/features.jpg)

- **Unique item numbers** — Two players can win the same crate reward and still tell their copies apart.
- **Live catalog** — Open `/ti` to browse every numbered item. The menu updates while you’re looking at it.
- **Original and current owners** — See who claimed an item first, who has it now, and how long each has had it.
- **Death announcements** — When a tracked item drops on death, players can hover over its name in chat.
- **Persistent records** — Keep your catalog in YAML or SQLite, or share ownership and item numbers across servers with MySQL.
- **Crate rewards** — Save one sword and give each winner a freshly numbered copy. Use a console command or map an ExcellentCrates reward.
- **Integrations** — Show counts and owners with PlaceholderAPI, send announcements to Discord, or build your own integration with the [Bukkit service and events](docs/integrations.md#developer-api).
- **Custom catalog** — Choose the slots for items, buttons, and decorations. Show the current page and item count in button names or lore.
- **Colors and gradients** — Style new item numbers, titles, lore, and chat with two-color gradients, hex colors, or familiar `&` codes.
- **Optional sounds** — Play a sound when a player earns a number, opens the menu, changes page, or clicks an unavailable arrow.
- **Admin protection** — Staff can prepare rewards without accidentally claiming them.

## ![How it works](docs/images/how-it-works.jpg)

1. Hold a reward in your main hand and run `/ti mark`. This makes it a template.
2. Put the marked item in a crate, give it away at an event, or hand it to a player.
3. When the first eligible player receives it, the item gets a number such as **[#1]**. Stacks get individual numbers once split into single items.
4. Run `/ti` and hover over the reward. The catalog adds ownership details below its original lore. The lore on the item itself stays intact.
5. Trade it to another player. The current owner changes and the first owner stays on record.

## ![Commands](docs/images/commands.jpg)

Use `/ti` or `/trackeditems`.

| Command | What it does |
| --- | --- |
| `/ti` | Open the catalog. |
| `/ti mark` | Mark the held item as a template. |
| `/ti unmark` | Clear the held template or remove its number and catalog entry. You keep the item. |
| `/ti remove <player> <id>` | Remove one record after checking its current owner. Tab completes owners and numbers. |
| `/ti reset` | Show the confirmation prompt. Run `/ti reset confirm` to clear the entire catalog. |
| `/ti reward save <key>` | Save a copy of one held, unnumbered reward. |
| `/ti reward give <player> <key>` | Give a fresh copy to an online player. Also works from the console. |
| `/ti reward list` | Show the saved reward keys. |
| `/ti reward delete <key>` | Delete the saved template. Players keep their items. |
| `/ti reload` | Reload settings and close open catalogs. Storage changes require a restart. |
| `/ti about` | Show plugin details and command help. |

<details>
<summary>Removing a dropped item or resetting the catalog</summary>

Use `/ti remove Alex #12` if Alex owns item 12. If the item is on the ground, use `/ti remove - 12`.

Removal and reset clear the numbers on items held by online players. Copies in containers or offline inventories may still show an old number. Retired numbers are never assigned again.

</details>

## ![Permissions](docs/images/permissions.jpg)

| Permission | Default | Access |
| --- | --- | --- |
| `trackeditems.use` | Everyone | Open the catalog. |
| `trackeditems.admin` | Operators | Manage items and saved rewards, reset the catalog, and reload settings. |

Anyone can use `/ti about`. By default, players with `trackeditems.admin` are skipped during ownership scans.

## ![Requirements](docs/images/requirements.jpg)

- **Spigot, Paper, Purpur, or Folia 1.21.11** with **Java 21**
- **Paper 26.1.2, 26.2, or 26.3** with **Java 25**
- One JAR with no extra plugins. See below for the earlier 1.21 builds we tested.

<details>
<summary>Tested versions and server differences</summary>

| Server | Minecraft versions tested across releases | Java |
| --- | --- | --- |
| Paper | 1.21, 1.21.1, 1.21.4, 1.21.8, 1.21.10, 1.21.11 | 21 |
| Spigot, Purpur, Folia | 1.21.11 | 21 |
| Paper | 26.1.2, 26.2, 26.3 | 25 |

The 1.2.0 integrations were tested on Paper 1.21.11 with Java 21. The other server versions in this table were tested with earlier releases. Servers below 1.21 cannot load this build.

On Spigot, direct grants from other plugins may take until the next scan to appear. Death messages show a text tooltip with the name, visible enchantments, and lore. Paper and its forks provide native item previews and extra inventory events. On Folia, cleanup in another region may take an extra tick.

</details>

## ![Installation](docs/images/installation.jpg)

1. [Download TrackedItems from SpigotMC](https://www.spigotmc.org/resources/tracked-items-track-legendary-items-across-your-server.141458/) or build from source below for the latest settings and compatibility fixes.
2. Place the JAR in your server’s `plugins/` folder and restart.
3. Open `plugins/TrackedItems/` and edit the files below. Back up this folder and the active catalog. The default catalog is `data.yml`.
4. Run `/ti reload`. Hold an item, run `/ti mark`, and give it to a player without admin permissions.

| File | What you can change |
| --- | --- |
| [config.yml](src/main/resources/config.yml) | Number style, inventory checks, excluded worlds and game modes, death announcements, and sounds |
| [guis.yml](src/main/resources/guis.yml) | Title, rows, item slots, decorations, buttons, refresh interval, and ownership lore |
| [messages.yml](src/main/resources/messages.yml) | Chat prefix, command replies, error messages, and `/ti about` |
| [integrations.yml](src/main/resources/integrations.yml) | Discord notifications, ExcellentCrates mappings, YAML, SQLite, and shared MySQL settings |

**Upgrading to 1.2.0?** Stop the server, back up the plugin folder, replace the old JAR, and start the server. Existing YAML catalogs stay active. To share a catalog, follow the [MySQL migration instructions](docs/integrations.md#storage-and-networks) before enabling a second server.

For pre-1.1 configs, TrackedItems backs up the old `config.yml` and moves `gui` and `tracked-item-lore` into `guis.yml`. Existing menu settings take priority.

<details>
<summary>Give new numbers a gradient and customize the catalog</summary>

Edit the matching keys in each file. Keep the rest of your settings and use spaces for indentation. Quote text, including hex colors, and leave numbers and booleans unquoted.

**In `config.yml`**, use just the opening gradient tag for item numbers. The plugin adds the number and closes the gradient automatically. This example also plays a sound when someone receives a new number.

```yaml
settings:
  number-style: "&l<gradient:#FF7A00:#FFD166>"

sounds:
  assigned: "minecraft:entity.player.levelup"
```

**In `guis.yml`**, this layout shows 14 items per page, adds a border, and puts a page counter on the book. Slot numbers start at zero in the top left. Each row has nine slots.

```yaml
gui:
  title: "<gradient:#FF7A00:#FFD166><b>Server Relics</b></gradient>"
  rows: 4
  item-slots: ["10-16", "19-25"]
  decorations:
    border:
      slots: ["0-8"]
      material: ORANGE_STAINED_GLASS_PANE
      name: " "
      glow: true
  info-item:
    slot: 31
    name: "&ePage {page} of {pages} &7({total} items)"
```

**In `messages.yml`**, use a matching chat prefix or set it to `""` to hide it.

```yaml
prefix: "<gradient:#FF7A00:#FFD166><b>Relics</b></gradient> &7» &r"
```

Use `&#55FFFF` or `<#55FFFF>` for a single color. Each gradient takes two hex colors and stays on one line. A span that would exceed 256 gradient characters on a line uses its first color. In death announcements, keep the hoverable `{item}` outside the gradient.

Save and run `/ti reload`. A successful reload closes open menus. If a setting fails validation, your previous settings stay active. Fix the reported issue and run the command again.

</details>

<details>
<summary>Move an older Paper catalog to Spigot</summary>

1. Stop the server and back up the whole `plugins/TrackedItems/` folder, including `data.yml`.
2. If you used the original Paper-only plugin, start the new JAR on Paper first. Wait for the catalog to load, then shut the server down normally. This adds a Spigot-readable preview to each old Paper snapshot.
3. Copy the updated folder and JAR to Spigot on the same Minecraft version. Check the names, lore, and owners in `/ti`.

Skipping conversion leaves the IDs and owners intact, but Spigot displays a paper icon for unreadable previews. You can still convert them on Paper later. If `data.yml` is damaged, restore a backup before restarting.

</details>

<details>
<summary>Build and test the current source</summary>

Use JDK 21. On Windows, the included script downloads Gradle 8.14.3 on first use.

```bat
gradlew.bat build
```

With Gradle 8.14.3 installed, use `gradle build` on other platforms. The build runs the tests and produces `build/libs/TrackedItems-1.2.0.jar`.

For a quick in-game check, transfer a numbered item between players, verify both owners in the catalog, then restart and check again. On Folia, try removing an item held by someone in another region.

</details>
