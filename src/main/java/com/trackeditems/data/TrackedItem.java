package com.trackeditems.data;

import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Base64;
import java.util.UUID;

/**
 * A persistent record of a single tracked item, keyed by its unique tracked id.
 * Stores ownership history and a snapshot of the original item for GUI display.
 */
public class TrackedItem {

    private final int id;

    private final UUID originalOwner;
    private String originalOwnerName;
    private final long originalTimestamp;

    @Nullable
    private UUID currentOwner;
    @Nullable
    private String currentOwnerName;
    private long currentTimestamp;

    /** Base64 of {@link ItemStack#serializeAsBytes()} for the original item. */
    private final String snapshotBase64;

    /** Last known plain-text name of the original item (for reference/logs). */
    private String lastName;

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
        this.currentOwner = currentOwner;
        this.currentOwnerName = currentOwnerName;
        this.currentTimestamp = currentTimestamp;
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

    @Nullable
    public UUID getCurrentOwner() {
        return currentOwner;
    }

    @Nullable
    public String getCurrentOwnerName() {
        return currentOwnerName;
    }

    /** Updates the current owner's display name without touching the timestamp. */
    public void setCurrentOwnerName(String currentOwnerName) {
        this.currentOwnerName = currentOwnerName;
    }

    public long getCurrentTimestamp() {
        return currentTimestamp;
    }

    public boolean hasCurrentOwner() {
        return currentOwner != null;
    }

    /** Sets the current owner (and timestamp = now). */
    public void setCurrentOwner(UUID uuid, String name) {
        this.currentOwner = uuid;
        this.currentOwnerName = name;
        this.currentTimestamp = System.currentTimeMillis();
    }

    /** Clears the current owner (e.g. the item dropped on death / was dropped). */
    public void clearCurrentOwner() {
        this.currentOwner = null;
        this.currentOwnerName = null;
        this.currentTimestamp = System.currentTimeMillis();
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
     * @return the deserialized item, or {@code null} if the snapshot is missing/corrupt
     */
    @Nullable
    public ItemStack toSnapshotItem() {
        if (snapshotBase64 == null || snapshotBase64.isEmpty()) {
            return null;
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(snapshotBase64);
            return ItemStack.deserializeBytes(bytes);
        } catch (Exception ex) {
            return null;
        }
    }

    /** Encodes an item into the Base64 form used by the snapshot field. */
    public static String encodeSnapshot(ItemStack item) {
        return Base64.getEncoder().encodeToString(item.serializeAsBytes());
    }
}
