package com.trackeditems.data;

import com.trackeditems.TrackedItemsPlugin;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Persists tracked item records to {@code data.yml} so the catalog survives
 * server restarts. Holds the in-memory map of id &rarr; {@link TrackedItem} and
 * the counter for the next id to hand out.
 */
public class DataManager {

    private final TrackedItemsPlugin plugin;
    private final File file;

    private final Map<Integer, TrackedItem> items = new LinkedHashMap<>();
    private List<TrackedItem> sorted;
    private BukkitTask pendingSave;
    private boolean loaded;
    private int nextId = 1;

    public DataManager(TrackedItemsPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    /** Loads (or creates) data.yml into memory. */
    public void load() {
        loaded = false;
        items.clear();
        sorted = null;
        nextId = 1;

        if (Files.notExists(file.toPath())) {
            loaded = true;
            if (!save()) {
                loaded = false;
                throw new IllegalStateException("Could not create " + file);
            }
            return;
        }

        // loadConfiguration() silently returns an empty config on parse errors.
        // Fail closed so even onDisable cannot overwrite a damaged catalog.
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
            if (!yaml.isInt("next-id") || yaml.getInt("next-id") < 1
                    || (yaml.contains("items") && !yaml.isConfigurationSection("items"))) {
                throw new IllegalArgumentException("Invalid next-id or items section");
            }
            nextId = yaml.getInt("next-id");
            ConfigurationSection records = yaml.getConfigurationSection("items");
            if (records != null) {
                for (String key : records.getKeys(false)) {
                    ConfigurationSection section = records.getConfigurationSection(key);
                    if (section == null || !section.isInt("id") || section.getInt("id") < 1
                            || !key.equals(Integer.toString(section.getInt("id")))) {
                        throw new IllegalArgumentException("Invalid tracked item ID at items." + key);
                    }
                    TrackedItem record = read(section);
                    items.put(record.getId(), record);
                    nextId = Math.max(nextId, Math.incrementExact(record.getId()));
                }
            }
        } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
            throw new IllegalStateException("Cannot load " + file + ". Fix the file before restarting.", ex);
        }
        loaded = true;
        plugin.getLogger().info("Loaded " + items.size() + " tracked item(s); next id = " + nextId + ".");
    }

    private TrackedItem read(ConfigurationSection s) {
        int id = s.getInt("id");

        UUID originalOwner = UUID.fromString(s.getString("original-owner-uuid"));
        String originalOwnerName = s.getString("original-owner-name", "Unknown");
        long originalTimestamp = s.getLong("original-timestamp", System.currentTimeMillis());

        UUID currentOwner = null;
        String currentOwnerUuid = s.getString("current-owner-uuid", "");
        if (currentOwnerUuid != null && !currentOwnerUuid.isEmpty()) {
            currentOwner = UUID.fromString(currentOwnerUuid);
        }
        String currentOwnerName = s.getString("current-owner-name", null);
        long currentTimestamp = s.getLong("current-timestamp", originalTimestamp);

        String snapshot = s.getString("snapshot", "");
        String lastName = s.getString("last-name", "");

        return new TrackedItem(id, originalOwner, originalOwnerName, originalTimestamp,
                currentOwner, currentOwnerName, currentTimestamp, snapshot, lastName);
    }

    /** Combine all inventory changes in a tick into a single catalog write. */
    public void requestSave() {
        if (pendingSave == null) {
            pendingSave = plugin.getServer().getScheduler().runTask(plugin, () -> {
                pendingSave = null;
                save();
            });
        }
    }

    /** Flush on the server thread, replacing the old file only after a complete write. */
    public boolean save() {
        if (!loaded) {
            return false;
        }
        if (pendingSave != null) {
            pendingSave.cancel();
            pendingSave = null;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("next-id", nextId);

        for (TrackedItem record : items.values()) {
            String path = "items." + record.getId();
            yaml.set(path + ".id", record.getId());
            yaml.set(path + ".original-owner-uuid", record.getOriginalOwner().toString());
            yaml.set(path + ".original-owner-name", record.getOriginalOwnerName());
            yaml.set(path + ".original-timestamp", record.getOriginalTimestamp());
            yaml.set(path + ".current-owner-uuid",
                    record.getCurrentOwner() == null ? "" : record.getCurrentOwner().toString());
            yaml.set(path + ".current-owner-name", record.getCurrentOwnerName());
            yaml.set(path + ".current-timestamp", record.getCurrentTimestamp());
            yaml.set(path + ".snapshot", record.getSnapshotBase64());
            yaml.set(path + ".last-name", record.getLastName());
        }

        try {
            Path folder = Files.createDirectories(plugin.getDataFolder().toPath());
            Path temp = Files.createTempFile(folder, "data-", ".tmp");
            try {
                yaml.save(temp.toFile());
                try {
                    Files.move(temp, file.toPath(), StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ex) {
                    Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
            return true;
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save data.yml", ex);
            return false;
        }
    }

    /** Reserves and returns the next unique tracked id. */
    public int reserveNextId() {
        if (nextId == Integer.MAX_VALUE) {
            throw new IllegalStateException("No tracked item IDs left");
        }
        return nextId++;
    }

    /** Adds (or replaces) a record in memory. Caller is responsible for save(). */
    public void put(TrackedItem record) {
        items.put(record.getId(), record);
        sorted = null;
    }

    @Nullable
    public TrackedItem get(int id) {
        return items.get(id);
    }

    public boolean has(int id) {
        return items.containsKey(id);
    }

    /** Removes a single tracked record. Caller is responsible for save(). */
    @Nullable
    public TrackedItem remove(int id) {
        sorted = null;
        return items.remove(id);
    }

    /** Keep IDs monotonic: offline players and containers can still hold old IDs. */
    public int clearAll() {
        int removed = items.size();
        items.clear();
        sorted = null;
        return removed;
    }

    /** All tracked items, sorted ascending by id (catalog order). */
    public List<TrackedItem> getAllSorted() {
        if (sorted == null) {
            sorted = items.values().stream().sorted(Comparator.comparingInt(TrackedItem::getId)).toList();
        }
        return sorted;
    }

    public int size() {
        return items.size();
    }
}
