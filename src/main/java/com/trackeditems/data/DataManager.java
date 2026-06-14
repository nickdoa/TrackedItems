package com.trackeditems.data;

import com.trackeditems.TrackedItemsPlugin;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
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
    private int nextId = 1;

    public DataManager(TrackedItemsPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    /** Loads (or creates) data.yml into memory. */
    public void load() {
        items.clear();
        nextId = 1;

        if (!file.exists()) {
            plugin.getDataFolder().mkdirs();
            save();
            return;
        }

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        nextId = Math.max(1, yaml.getInt("next-id", 1));

        ConfigurationSection itemsSection = yaml.getConfigurationSection("items");
        if (itemsSection != null) {
            for (String key : itemsSection.getKeys(false)) {
                ConfigurationSection s = itemsSection.getConfigurationSection(key);
                if (s == null) {
                    continue;
                }
                try {
                    TrackedItem record = read(s);
                    items.put(record.getId(), record);
                    if (record.getId() >= nextId) {
                        nextId = record.getId() + 1;
                    }
                } catch (Exception ex) {
                    plugin.getLogger().log(Level.WARNING,
                            "Skipping malformed tracked item entry '" + key + "' in data.yml", ex);
                }
            }
        }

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

    /** Writes the in-memory state back to data.yml. */
    public synchronized void save() {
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
            plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save data.yml", ex);
        }
    }

    /** Reserves and returns the next unique tracked id. */
    public synchronized int reserveNextId() {
        return nextId++;
    }

    /** Adds (or replaces) a record in memory. Caller is responsible for save(). */
    public void put(TrackedItem record) {
        items.put(record.getId(), record);
    }

    @Nullable
    public TrackedItem get(int id) {
        return items.get(id);
    }

    public boolean has(int id) {
        return items.containsKey(id);
    }

    /** All tracked items, sorted ascending by id (catalog order). */
    public List<TrackedItem> getAllSorted() {
        List<TrackedItem> list = new ArrayList<>(items.values());
        list.sort(Comparator.comparingInt(TrackedItem::getId));
        return list;
    }

    public int size() {
        return items.size();
    }
}
