package com.trackeditems.integration;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.api.TrackedItemsApi;
import com.trackeditems.config.PluginConfig;
import com.trackeditems.data.TrackedItem;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Level;

/** Templates survive restarts. Each delivery decodes a new stack without copying a live ID. */
public final class CrateRewards implements Listener {
    private final TrackedItemsPlugin plugin;
    private final PluginConfig config;
    private final TrackedItemsApi api;
    private final Path file;
    private volatile Map<String, String> rewards;

    public CrateRewards(TrackedItemsPlugin plugin, TrackedItemsApi api) {
        this.plugin = plugin;
        this.api = api;
        this.config = plugin.getPluginConfig();
        file = plugin.getDataFolder().toPath().resolve("rewards.yml");
        var entries = new TreeMap<String, String>();
        if (Files.exists(file)) {
            var yaml = new YamlConfiguration();
            try {
                yaml.load(file.toFile());
                for (String key : yaml.getKeys(false)) {
                    if (!key.matches("[a-z0-9_-]{1,48}") || !yaml.isString(key)) {
                        throw new IOException("Invalid reward entry");
                    }
                    entries.put(key, yaml.getString(key));
                }
            } catch (Exception ex) {
                throw new IllegalStateException("Cannot load rewards.yml. Check the file before restarting.", ex);
            }
        }
        rewards = Map.copyOf(entries);
    }

    public List<String> names() {
        return rewards.keySet().stream().sorted().toList();
    }

    public void command(CommandSender sender, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (args.length == 2 && action.equals("list")) {
            config.send(sender, "reward-list", "{keys}", String.join(", ", names()));
            return;
        }
        if (!(args.length == 3 && (action.equals("save") || action.equals("delete")))
                && !(args.length == 4 && action.equals("give"))) {
            config.send(sender, "reward-usage");
            return;
        }
        String key = args[args.length - 1].toLowerCase(Locale.ROOT);
        if (!key.matches("[a-z0-9_-]{1,48}")) {
            config.send(sender, "reward-key");
            return;
        }
        if (action.equals("give")) {
            Player player = plugin.getServer().getPlayerExact(args[2]);
            if (player == null) {
                config.send(sender, "reward-offline", "{player}", args[2]);
                return;
            }
            deliver(player, key, sender);
            return;
        }
        String encoded = null;
        if (action.equals("save")) {
            if (!(sender instanceof Player player)) {
                config.send(sender, "players-only");
                return;
            }
            try {
                encoded = TrackedItem.encodeSnapshot(api.template(player.getInventory().getItemInMainHand()));
            } catch (IllegalArgumentException ex) {
                config.send(sender, "reward-item");
                return;
            }
        }
        try {
            config.send(sender, change(key, encoded), "{key}", key);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Could not store rewards.yml", ex);
            config.send(sender, "reward-error");
        }
    }

    synchronized String change(String key, String encoded) throws IOException {
        if (encoded == null && !rewards.containsKey(key)) {
            return "reward-missing";
        }
        if (encoded != null && rewards.containsKey(key)) {
            return "reward-exists";
        }
        var next = new TreeMap<>(rewards);
        if (encoded == null) {
            next.remove(key);
        } else {
            next.put(key, encoded);
        }
        var yaml = new YamlConfiguration();
        next.forEach(yaml::set);
        Path temp = Files.createTempFile(file.getParent(), "reward-", ".tmp");
        try {
            yaml.save(temp.toFile());
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
        rewards = Map.copyOf(next);
        return encoded == null ? "reward-deleted" : "reward-saved";
    }

    private void deliver(Player player, String key, CommandSender sender) {
        String encoded = rewards.get(key);
        String name = player.getName();
        plugin.getTasks().runFor(player, () -> {
            ItemStack stack = TrackedItem.decodeSnapshot(encoded);
            boolean valid = stack != null && stack.getAmount() == 1 && api.isTemplate(stack);
            if (valid) {
                int slot = player.getInventory().firstEmpty();
                if (slot < 0) {
                    player.getWorld().dropItemNaturally(player.getLocation(), stack);
                } else {
                    player.getInventory().setItem(slot, stack);
                    api.scan(player);
                }
            }
            Runnable reply = () -> config.send(sender, valid ? "reward-delivered" : "reward-missing",
                    "{key}", key, "{player}", name);
            if (sender instanceof Player admin) {
                plugin.getTasks().runFor(admin, reply);
            } else {
                reply.run();
            }
        });
    }

    /** Keep the optional ExcellentCrates and nightcore classes out of the plugin's classpath. */
    public void hookExcellentCrates() {
        var manager = plugin.getServer().getPluginManager();
        var crates = manager.getPlugin("ExcellentCrates");
        if (crates == null || !crates.isEnabled()) {
            if (!config.integrations().crateRewards().isEmpty()) {
                plugin.getLogger().warning("ExcellentCrates mappings are configured but ExcellentCrates is unavailable.");
            }
            return;
        }
        try {
            var type = crates.getClass().getClassLoader().loadClass(
                    "su.nightexpress.excellentcrates.api.event.CrateObtainRewardEvent").asSubclass(Event.class);
            var getPlayer = type.getMethod("getPlayer");
            var getCrate = type.getMethod("getCrate");
            var getReward = type.getMethod("getReward");
            var crateId = getCrate.getReturnType().getMethod("getId");
            var rewardId = getReward.getReturnType().getMethod("getId");
            manager.registerEvent(type, this, EventPriority.MONITOR, (listener, event) -> {
                var mappings = config.integrations().crateRewards();
                if (mappings.isEmpty() || !type.isInstance(event)) {
                    return;
                }
                try {
                    String id = crateId.invoke(getCrate.invoke(event)) + ":" + rewardId.invoke(getReward.invoke(event));
                    String key = mappings.get(id.toLowerCase(Locale.ROOT));
                    if (key != null) {
                        deliver((Player) getPlayer.invoke(event), key, plugin.getServer().getConsoleSender());
                    }
                } catch (ReflectiveOperationException ex) {
                    throw new EventException(ex);
                }
            }, plugin, true);
        } catch (ReflectiveOperationException | LinkageError | ClassCastException ex) {
            plugin.getLogger().warning("This ExcellentCrates API is unsupported. Use /ti reward give instead.");
        }
    }
}
