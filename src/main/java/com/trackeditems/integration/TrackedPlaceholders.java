package com.trackeditems.integration;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.data.DataManager;
import com.trackeditems.data.TrackedItem;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.UUID;

/** Only loaded if PlaceholderAPI is installed. No inventory or database access on scoreboard threads. */
public final class TrackedPlaceholders extends PlaceholderExpansion {
    private final DataManager data;
    private final String version;

    TrackedPlaceholders(DataManager data, String version) {
        this.data = data;
        this.version = version;
    }

    public static Runnable install(TrackedItemsPlugin plugin) {
        var expansion = new TrackedPlaceholders(plugin.getDataManager(), plugin.getDescription().getVersion());
        if (!expansion.register()) {
            plugin.getLogger().warning("Could not register the trackeditems placeholders.");
            return () -> {};
        }
        return expansion::unregister;
    }

    @Override public @NotNull String getIdentifier() { return "trackeditems"; }
    @Override public @NotNull String getAuthor() { return "nickdoa"; }
    @Override public @NotNull String getVersion() { return version; }
    @Override public boolean persist() { return true; }

    @Override
    public @Nullable String onRequest(@Nullable OfflinePlayer player, @NotNull String params) {
        String key = params.toLowerCase(Locale.ROOT);
        if (key.equals("total")) {
            return Integer.toString(data.size());
        }
        if (key.equals("owned") || key.equals("first") || key.equals("unowned")) {
            UUID id = player == null ? null : player.getUniqueId();
            int count = 0;
            for (TrackedItem item : data.getAllSorted()) {
                boolean matches = switch (key) {
                    case "first" -> item.getOriginalOwner().equals(id);
                    case "owned" -> id != null && id.equals(item.getCurrentOwner());
                    default -> !item.hasCurrentOwner();
                };
                if (matches) {
                    count++;
                }
            }
            return Integer.toString(count);
        }
        int split = key.indexOf('_');
        if (split < 0) {
            return null;
        }
        String field = key.substring(0, split);
        if (!field.equals("owner") && !field.equals("original") && !field.equals("name")) {
            return null;
        }
        TrackedItem item;
        try {
            item = data.get(Integer.parseInt(key.substring(split + 1)));
        } catch (NumberFormatException invalid) {
            return null;
        }
        if (item == null) {
            return "";
        }
        return switch (field) {
            case "original" -> item.getOriginalOwnerName();
            case "name" -> item.getLastName();
            default -> java.util.Objects.toString(item.getCurrentOwnerName(), "None");
        };
    }
}
