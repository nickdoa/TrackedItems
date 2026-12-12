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
public final class ItemKeys {

    private final org.bukkit.NamespacedKey templateKey;
    private final org.bukkit.NamespacedKey idKey;

    public ItemKeys(Plugin plugin) {
        this.templateKey = new org.bukkit.NamespacedKey(plugin, "template");
        this.idKey = new org.bukkit.NamespacedKey(plugin, "id");
    }

    private static boolean isEmpty(@Nullable ItemStack item) {
        return item == null || item.getType() == Material.AIR || item.getAmount() <= 0;
    }

    /** True if the item carries the tracked-template tag. */
    public boolean isTemplate(@Nullable ItemStack item) {
        if (isEmpty(item)) {
            return false;
        }
        return item.getPersistentDataContainer().has(templateKey, PersistentDataType.BYTE);
    }

    /** True if the item has already been assigned a tracked id. */
    public boolean hasId(@Nullable ItemStack item) {
        if (isEmpty(item)) {
            return false;
        }
        return item.getPersistentDataContainer().has(idKey, PersistentDataType.INTEGER);
    }

    /** Returns the assigned tracked id, or {@code null} if none. */
    @Nullable
    public Integer getId(@Nullable ItemStack item) {
        if (isEmpty(item)) {
            return null;
        }
        var tags = item.getPersistentDataContainer();
        return tags.has(idKey, PersistentDataType.INTEGER) ? tags.get(idKey, PersistentDataType.INTEGER) : null;
    }

    /** True if the item is either a template or already tracked. */
    public boolean isManaged(@Nullable ItemStack item) {
        if (isEmpty(item)) {
            return false;
        }
        var tags = item.getPersistentDataContainer();
        return tags.has(templateKey, PersistentDataType.BYTE) || tags.has(idKey, PersistentDataType.INTEGER);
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
