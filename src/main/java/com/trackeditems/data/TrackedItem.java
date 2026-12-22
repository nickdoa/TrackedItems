package com.trackeditems.data;

import org.bukkit.Bukkit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

/**
 * A persistent record of a single tracked item, keyed by its unique tracked id.
 * Stores ownership history and a snapshot of the original item for GUI display.
 */
public class TrackedItem {

    private static final String YAML_V1 = "yaml1:";
    private static final Method PAPER_READER = findPaperReader();
    private static final Method PAPER_WRITER = findPaperWriter();

    /** Read once when rendering or persisting multiple ownership fields. */
    public record Ownership(@Nullable UUID uuid, @Nullable String name, long timestamp) {}

    private final int id;

    private final UUID originalOwner;
    private volatile String originalOwnerName;
    private final long originalTimestamp;

    private volatile Ownership ownership;

    /** Versioned Bukkit YAML or a legacy unprefixed Paper byte snapshot. */
    private final String snapshotBase64;

    /** Last known plain-text name of the original item (for reference/logs). */
    private volatile String lastName;

    public TrackedItem(int id,
                       UUID originalOwner,
                       String originalOwnerName,
                       long originalTimestamp,
                       @Nullable UUID currentOwner,
                       @Nullable String currentOwnerName,
                       long currentTimestamp,
                       String snapshotBase64,
                       String lastName) {
        this.id = id;
        this.originalOwner = originalOwner;
        this.originalOwnerName = originalOwnerName;
        this.originalTimestamp = originalTimestamp;
        this.ownership = new Ownership(currentOwner, currentOwnerName, currentTimestamp);
        this.snapshotBase64 = snapshotBase64;
        this.lastName = lastName;
    }

    public int getId() {
        return id;
    }

    public UUID getOriginalOwner() {
        return originalOwner;
    }

    public String getOriginalOwnerName() {
        return originalOwnerName;
    }

    public void setOriginalOwnerName(String originalOwnerName) {
        this.originalOwnerName = originalOwnerName;
    }

    public long getOriginalTimestamp() {
        return originalTimestamp;
    }

    public Ownership getOwnership() {
        return ownership;
    }

    @Nullable
    public UUID getCurrentOwner() {
        return ownership.uuid();
    }

    @Nullable
    public String getCurrentOwnerName() {
        return ownership.name();
    }

    /** Updates the current owner's display name without touching the timestamp. */
    public synchronized void setCurrentOwnerName(String currentOwnerName) {
        Ownership owner = ownership;
        if (owner.uuid() != null) {
            ownership = new Ownership(owner.uuid(), currentOwnerName, owner.timestamp());
        }
    }

    public long getCurrentTimestamp() {
        return ownership.timestamp();
    }

    public boolean hasCurrentOwner() {
        return ownership.uuid() != null;
    }

    /** Sets the current owner (and timestamp = now). */
    public synchronized void setCurrentOwner(UUID uuid, String name) {
        ownership = new Ownership(uuid, name, System.currentTimeMillis());
    }

    /** Clears the current owner (e.g. the item dropped on death / was dropped). */
    public synchronized void clearCurrentOwner() {
        ownership = new Ownership(null, null, System.currentTimeMillis());
    }

    public String getSnapshotBase64() {
        return snapshotBase64;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    /**
     * Rebuilds the original {@link ItemStack} from the stored snapshot.
     *
     * @return the deserialized item, or {@code null} for a missing, corrupt or unsupported snapshot
     */
    @Nullable
    public ItemStack toSnapshotItem() {
        return decodeSnapshot(snapshotBase64);
    }

    @Nullable
    public static ItemStack decodeSnapshot(String snapshotBase64) {
        if (snapshotBase64 == null || snapshotBase64.isEmpty()) {
            return null;
        }
        try {
            if (snapshotBase64.startsWith(YAML_V1)) {
                byte[] bytes = Base64.getDecoder().decode(snapshotBase64.substring(YAML_V1.length()));
                YamlConfiguration yaml = new YamlConfiguration();
                yaml.loadFromString(new String(bytes, StandardCharsets.UTF_8));
                if (yaml.isString("paper")) {
                    if (PAPER_READER != null) {
                        return readPaper(yaml.getString("paper"));
                    }
                    // The extra preview is for same-version transfers to Spigot.
                    // Keep the native snapshot intact for a move back to Paper.
                    return Bukkit.getItemFactory().createItemStack(yaml.getString("preview"));
                }
                return yaml.getItemStack("item");
            }
            return readPaper(snapshotBase64);
        } catch (InvalidConfigurationException | ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    @Nullable
    private static ItemStack readPaper(String encoded) throws ReflectiveOperationException {
        return PAPER_READER == null ? null :
                (ItemStack) PAPER_READER.invoke(null, Base64.getDecoder().decode(encoded));
    }

    @Nullable
    private static Method findPaperReader() {
        try {
            return ItemStack.class.getMethod("deserializeBytes", byte[].class);
        } catch (NoSuchMethodException ex) {
            return null;
        }
    }

    @Nullable
    private static Method findPaperWriter() {
        try {
            return ItemStack.class.getMethod("serializeAsBytes");
        } catch (NoSuchMethodException ex) {
            return null;
        }
    }

    /** Upgrade old snapshots on Paper, where the original bytes can be decoded. */
    static String upgradeSnapshot(String encoded) {
        if (PAPER_READER == null || encoded.isEmpty() || encoded.startsWith(YAML_V1)) {
            return encoded;
        }
        try {
            return paperSnapshot(encoded, readPaper(encoded));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return encoded;
        }
    }

    /** Paper's ItemStack YAML schema cannot be decoded by standard Spigot. */
    public static String encodeSnapshot(ItemStack item) {
        if (PAPER_WRITER != null && PAPER_READER != null) {
            try {
                byte[] bytes = (byte[]) PAPER_WRITER.invoke(item);
                return paperSnapshot(Base64.getEncoder().encodeToString(bytes), item);
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException("Could not save the Paper item snapshot", ex);
            }
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("item", item);
        return encode(yaml);
    }

    private static String paperSnapshot(String original, ItemStack item) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("paper", original);
        String type = item.getType().getKey().toString();
        var meta = item.getItemMeta();
        yaml.set("preview", meta == null ? type : type + meta.getAsComponentString());
        return encode(yaml);
    }

    private static String encode(YamlConfiguration yaml) {
        return YAML_V1 + Base64.getEncoder().encodeToString(yaml.saveToString().getBytes(StandardCharsets.UTF_8));
    }
}
