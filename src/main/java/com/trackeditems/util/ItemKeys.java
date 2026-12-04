package com.trackeditems.util;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

/**
 * Owns the {@link org.bukkit.NamespacedKey}s used to store hidden tracked-item
 * data on items via the {@link PersistentDataContainer}, plus small helpers for
 * reading/writing those tags safely.
 *
 * Two tags are used:
 * <ul>
 *   <li>{@code template} (byte) - the item is a tracked template (can become tracked).</li>
 *   <li>{@code id} (int) - the unique tracked item number, once assigned.</li>
 * </ul>
 */
public class ItemKeys {
    public static final int NONE = -1;
    public static final int TEMPLATE = 0;
    protected final org.bukkit.NamespacedKey templateKey;
    protected final org.bukkit.NamespacedKey idKey;

    public ItemKeys(Plugin plugin) {
        this.templateKey = new org.bukkit.NamespacedKey(plugin, "template");
        this.idKey = new org.bukkit.NamespacedKey(plugin, "id");
    }

    private static boolean isEmpty(@Nullable ItemStack item) {
        return item == null || item.getType() == Material.AIR || item.getAmount() <= 0;
    }

    /** Read once per inventory slot. Real IDs are always positive. */
    public int inspect(@Nullable ItemStack item) {
        return isEmpty(item) ? NONE : readTags(item);
    }

    protected int readTags(ItemStack item) {
        if (!item.hasItemMeta()) {
            return NONE;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return NONE;
        }
        PersistentDataContainer tags = meta.getPersistentDataContainer();
        if (tags.has(idKey, PersistentDataType.INTEGER)) {
            return tags.getOrDefault(idKey, PersistentDataType.INTEGER, NONE);
        }
        return tags.has(templateKey, PersistentDataType.BYTE) ? TEMPLATE : NONE;
    }

    public boolean isTemplate(@Nullable ItemStack item) {
        return inspect(item) == TEMPLATE;
    }

    /** True if the item has already been assigned a tracked id. */
    public boolean hasId(@Nullable ItemStack item) {
        return inspect(item) > 0;
    }

    /** Returns the assigned tracked id, or {@code null} if none. */
    @Nullable
    public Integer getId(@Nullable ItemStack item) {
        int id = inspect(item);
        return id > 0 ? id : null;
    }

    /** True if the item is either a template or already tracked. */
    public boolean isManaged(@Nullable ItemStack item) {
        return inspect(item) >= TEMPLATE;
    }

    /** Writes the template tag onto the given meta. */
    public void markTemplate(ItemMeta meta) {
        meta.getPersistentDataContainer().set(templateKey, PersistentDataType.BYTE, (byte) 1);
    }

    /** Writes the tracked id onto the given meta. */
    public void setId(ItemMeta meta, int id) {
        meta.getPersistentDataContainer().remove(templateKey);
        meta.getPersistentDataContainer().set(idKey, PersistentDataType.INTEGER, id);
    }

    /** Removes both the template and id tags from the given meta. */
    public void clearAll(ItemMeta meta) {
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.remove(templateKey);
        pdc.remove(idKey);
    }
}
