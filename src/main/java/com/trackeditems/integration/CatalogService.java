package com.trackeditems.integration;

import com.trackeditems.api.TrackedItemsApi;
import com.trackeditems.data.DataManager;
import com.trackeditems.data.TrackedItem;
import com.trackeditems.tracking.TrackingManager;
import com.trackeditems.util.ItemKeys;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Optional;

public final class CatalogService implements TrackedItemsApi {
    private final DataManager data;
    private final ItemKeys keys;
    private final TrackingManager tracking;

    public CatalogService(DataManager data, ItemKeys keys, TrackingManager tracking) {
        this.data = data;
        this.keys = keys;
        this.tracking = tracking;
    }

    public static Item snapshot(TrackedItem record) {
        var owner = record.getOwnership();
        return new Item(record.getId(), record.getLastName(), record.getOriginalOwner(),
                record.getOriginalOwnerName(), record.getOriginalTimestamp(),
                owner.uuid(), owner.name(), owner.timestamp());
    }

    @Override public Optional<Item> find(int id) {
        return Optional.ofNullable(data.get(id)).map(CatalogService::snapshot);
    }

    @Override public Optional<Item> find(ItemStack stack) {
        return find(keys.inspect(stack));
    }

    @Override public List<Item> catalog() {
        return data.getAllSorted().stream().map(CatalogService::snapshot).toList();
    }

    @Override public int size() { return data.size(); }
    @Override public boolean isTemplate(ItemStack stack) { return keys.isTemplate(stack); }

    @Override public ItemStack template(ItemStack original) {
        if (original == null || original.getType().isAir() || original.getAmount() != 1 || keys.hasId(original)) {
            throw new IllegalArgumentException("Choose one unnumbered item.");
        }
        ItemStack copy = original.clone();
        var meta = copy.getItemMeta();
        if (meta == null) {
            throw new IllegalArgumentException("This item cannot store tracking data.");
        }
        keys.markTemplate(meta);
        if (!copy.setItemMeta(meta)) {
            throw new IllegalArgumentException("Could not mark the reward.");
        }
        return copy;
    }

    @Override public void scan(Player player) {
        tracking.scheduleProcess(player);
    }
}
