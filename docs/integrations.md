# TrackedItems 1.2.0 integrations

Start with [integrations.yml](../src/main/resources/integrations.yml) in `plugins/TrackedItems/`. New installs and upgrades use YAML, with Discord and crate mappings disabled. Existing templates and numbered items keep working.

## PlaceholderAPI

Install PlaceholderAPI and restart. TrackedItems registers its own expansion. Try `/papi parse me %trackeditems_owned%` in game. No expansion download is needed.

| Placeholder | Result |
| --- | --- |
| `%trackeditems_total%` | Number of active items in the catalog |
| `%trackeditems_owned%` | Items the player currently owns |
| `%trackeditems_first%` | Active items this player originally claimed |
| `%trackeditems_unowned%` | Active items with no current owner |
| `%trackeditems_owner_12%` | Current owner of #12, or `None` after a drop |
| `%trackeditems_original_12%` | First owner of #12 |
| `%trackeditems_name_12%` | Saved item name before the number was added |

Replace `12` with an item number. A retired or unknown number returns empty text. Player counts return zero without a player. These placeholders are for plugins that read PlaceholderAPI, such as scoreboards and tab lists.

## Crate rewards

1. Hold one unnumbered item with the desired enchantments, name, and lore.
2. Run `/ti reward save comet` as an admin. Your original stays in your hand.
3. Test with `/ti reward give Alex comet` while Alex is online. Choose someone without `trackeditems.admin` for the first test.
4. Use either the console command or an event mapping for each reward. Using both for one roll gives two copies.

Saved templates live in `rewards.yml` on each server. Copy this file while stopped if every server should offer the same rewards. Use `/ti reward list` to check keys. To replace a template, delete it with `/ti reward delete comet` and save the new item. This leaves previous winners' copies alone.

**MonthlyCrates and other command rewards** can run the following as the console. MonthlyCrates uses `%player%`. Use your plugin's own player placeholder if different.

```text
ti reward give %player% comet
```

**ExcellentCrates** can grant an extra tracked reward when a particular reward rolls. For crate ID `summer` and reward ID `grand_prize`, edit the existing section in `integrations.yml` and run `/ti reload`.

```yaml
crates:
  excellentcrates:
    - "summer:grand_prize=comet"
```

A full inventory causes the copy to drop at the player's feet. The first eligible player to collect the template earns its number. Normal staff, world, and game mode exclusions apply. Console commands require an online recipient.

## Discord

1. Create an incoming webhook in a regular Discord text channel. Give each server a distinct label, such as `Survival` or `Factions`.
2. Set the `TRACKEDITEMS_DISCORD_WEBHOOK` environment variable before launching the server, or put the URL in `discord.webhook`. The environment variable takes priority. Keep both the URL and your configuration private.
3. Set `discord.enabled` to `true`. Run `/ti reload` after editing the file. Restart for environment changes.

```yaml
discord:
  enabled: true
  webhook: ""
  server: "Survival"
  messages:
    assigned: "**{server}** · {player} claimed {item} (#{id})."
    transferred: "{player} now owns {item} (#{id})."
    dropped: ""
    death: "{player} lost {item} (#{id}) on death."
```

Set any message to `""` to silence that event. A transfer includes picking up a previously dropped item. Notifications are independent of in-game broadcasts. Each server announces only local changes. Messages cannot ping users or roles. Delivery is best effort, with a bounded queue and one retry for rate limits.

## Storage and networks

| Backend | Where the catalog lives | Choose it for |
| --- | --- | --- |
| `yaml` | `data.yml` | A single server using the existing defaults |
| `sqlite` | `catalog.db` | A single server with a local database |
| `mysql` | Shared MySQL tables | Multiple servers tracking the same items |

### Move a YAML catalog

1. Stop the servers and back up the plugin folders. Pick one authoritative catalog. Separate servers that already issued the same numbers cannot be merged automatically.
2. Edit `storage.type` and set `storage.import-yaml` to `true` on the source server. For SQLite, keep the database on local disk. For MySQL, create an empty database and a user with CREATE, SELECT, INSERT and UPDATE on it. Give that user access from each server.
3. Start only the source server. Check `/ti`, the next number, and a few owners. TrackedItems imports only on first initialization, including the next unused ID. The original YAML file stays unchanged.
4. For MySQL, point each additional server at the same database and table prefix, leave import off, and start them. Keep Minecraft versions, player UUIDs, and the item metadata format consistent across the network.

```yaml
storage:
  type: "mysql"
  import-yaml: true
  sync-seconds: 3
  mysql:
    host: "db.example.com"
    port: 3306
    database: "minecraft"
    prefix: "trackeditems_"
    username: "trackeditems"
    password: ""
    ssl-mode: "VERIFY_IDENTITY"
```

Set `TRACKEDITEMS_MYSQL_PASSWORD` in the server environment or supply the password in the private file. Use a hostname covered by the server certificate. The default verifies the certificate and hostname. SQL uses the Minecraft server's JDBC drivers. A missing driver or failed connection stops plugin startup to protect the catalog.

**Storage changes require a restart.** Back up the active SQL database. Switching back to YAML opens its previous contents. Changes made in SQL are not exported to YAML.

### What syncs

Servers share item numbers, snapshots, owners, removals, and resets. Changes appear after the next poll, normally within three seconds. New IDs are reserved transactionally and never reused. Gaps can occur if a reward leaves an inventory before assignment.

Use a separate inventory sync plugin to move physical items between servers. It must preserve persistent item data. The catalog does not transfer inventories, settings, or saved crate templates. Stale ownership edits cannot overwrite a newer database revision. A network-wide reset retires the catalog for every server sharing that prefix.

## Developer API

Compile against `TrackedItems-1.2.0.jar` using `compileOnly files("libs/TrackedItems-1.2.0.jar")`. Add `depend: [TrackedItems]` to your plugin.yml. The server supplies the API at runtime.

```java
import com.trackeditems.api.TrackedItemEvent;
import com.trackeditems.api.TrackedItemsApi;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

public final class RewardLog extends JavaPlugin implements Listener {
    @Override public void onEnable() {
        TrackedItemsApi api = getServer().getServicesManager().load(TrackedItemsApi.class);
        if (api == null) return;
        getLogger().info("Tracked items " + api.size());
        getServer().getPluginManager().registerEvents(this, this);
    }

    @EventHandler public void onChange(TrackedItemEvent event) {
        getLogger().info(event.getCause() + " #" + event.getItem().id()
                + " by " + event.getPlayerName());
    }
}
```

- `api.find(id)`, `api.size()` and `api.catalog()` read the local cache. Item views are immutable. Timestamps use epoch milliseconds. A dropped item's current owner is null.
- `api.find(stack)` checks a numbered stack. `api.isTemplate(stack)` checks an unassigned template.
- `api.template(stack)` returns a marked copy of one unnumbered item. Deliver it using your own inventory logic, then call `api.scan(player)` to schedule a check. Use the player's owning thread for player and item operations.
- Events report local `ASSIGNED`, `TRANSFERRED`, `DROPPED` and `DEATH` changes on the player's thread. They fire before database persistence is guaranteed. Remote refreshes and administrative removals do not fire these events.
