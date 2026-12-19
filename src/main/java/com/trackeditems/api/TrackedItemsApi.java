package com.trackeditems.api;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Obtain through Bukkit.getServicesManager().load(TrackedItemsApi.class). */
public interface TrackedItemsApi {
    /** Times are epoch milliseconds. Both current owner fields can be null after a drop. */
    record Item(int id, String name, UUID originalOwner, String originalName, long firstClaimedAt,
                UUID currentOwner, String currentName, long ownerChangedAt) {}

    /** These lookups read immutable snapshots from the local cache and never query the database. */
    Optional<Item> find(int id);
    List<Item> catalog();
    int size();

    /** Access stacks and players on their owning server thread. Empty if the ID was retired. */
    Optional<Item> find(ItemStack stack);
    boolean isTemplate(ItemStack stack);

    /** Make a marked copy for a reward. Rejects air, stacks and already numbered items. */
    ItemStack template(ItemStack original);

    /** Check for delivered rewards on the player's next tick. Honors normal eligibility rules. */
    void scan(Player player);
}
