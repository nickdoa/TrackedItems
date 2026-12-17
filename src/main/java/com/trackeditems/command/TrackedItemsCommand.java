package com.trackeditems.command;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.config.PluginConfig;
import com.trackeditems.data.DataManager;
import com.trackeditems.data.TrackedItem;
import com.trackeditems.data.SqlDataManager;
import com.trackeditems.gui.GuiManager;
import com.trackeditems.tracking.TrackingManager;
import com.trackeditems.util.ItemKeys;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Handles {@code /trackeditems} and its alias {@code /ti}:
 * no args opens the catalog GUI; {@code mark}, {@code unmark}, {@code reload}
 * are admin sub-commands, and {@code about} shows plugin info.
 */
public class TrackedItemsCommand implements CommandExecutor, TabCompleter {

    private static final String ADMIN_PERM = "trackeditems.admin";
    private static final String USE_PERM = "trackeditems.use";
    private static final String UNOWNED = "-";

    private static final List<String> ALL_SUBS =
            List.of("mark", "unmark", "remove", "reset", "reload", "reward", "about");

    private final TrackedItemsPlugin plugin;
    private final PluginConfig config;
    private final DataManager data;
    private final GuiManager gui;
    private final TrackingManager tracking;
    private final ItemKeys keys;

    public TrackedItemsCommand(TrackedItemsPlugin plugin, PluginConfig config, DataManager data,
                               GuiManager gui, TrackingManager tracking, ItemKeys keys) {
        this.plugin = plugin;
        this.config = config;
        this.data = data;
        this.gui = gui;
        this.tracking = tracking;
        this.keys = keys;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (sender instanceof Player player) {
            plugin.getTasks().runFor(player, () -> execute(player, args));
        } else {
            execute(sender, args);
        }
        return true;
    }

    private void execute(CommandSender sender, String[] args) {
        try {
            dispatch(sender, args);
        } catch (SqlDataManager.StorageUnavailable ex) {
            config.send(sender, "storage-unavailable");
            plugin.getLogger().severe("Could not confirm the requested catalog change. Check SQL connectivity.");
        }
    }

    private void dispatch(CommandSender sender, String[] args) {
        if (args.length == 0) {
            openGui(sender);
            return;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "mark" -> doMark(sender);
            case "unmark" -> doUnmark(sender);
            case "remove" -> doRemove(sender, args);
            case "reset" -> doReset(sender, args);
            case "reload" -> doReload(sender);
            case "reward" -> {
                if (sender.hasPermission(ADMIN_PERM)) {
                    plugin.getRewards().command(sender, args);
                } else {
                    config.send(sender, "no-permission");
                }
            }
            case "about" -> config.sendAbout(sender);
            default -> config.send(sender, "unknown-command");
        }
    }

    private void openGui(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            config.send(sender, "players-only");
            return;
        }
        if (!player.hasPermission(USE_PERM)) {
            config.send(sender, "no-permission");
            return;
        }
        gui.open(player, 0);
    }

    private void doMark(CommandSender sender) {
        if (!sender.hasPermission(ADMIN_PERM)) {
            config.send(sender, "no-permission");
            return;
        }
        if (!(sender instanceof Player player)) {
            config.send(sender, "players-only");
            return;
        }

        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType() == Material.AIR) {
            config.send(sender, "empty-hand");
            return;
        }
        if (keys.hasId(hand)) {
            config.send(sender, "already-tracked", "{id}", String.valueOf(keys.getId(hand)));
            return;
        }
        if (keys.isTemplate(hand)) {
            config.send(sender, "already-marked");
            return;
        }

        ItemMeta meta = hand.getItemMeta();
        if (meta == null) {
            config.send(sender, "empty-hand");
            return;
        }
        keys.markTemplate(meta);
        hand.setItemMeta(meta);
        player.getInventory().setItemInMainHand(hand);

        config.send(sender, hand.getAmount() > 1 ? "marked-stack" : "marked");
    }

    private void doUnmark(CommandSender sender) {
        if (!sender.hasPermission(ADMIN_PERM)) {
            config.send(sender, "no-permission");
            return;
        }
        if (!(sender instanceof Player player)) {
            config.send(sender, "players-only");
            return;
        }

        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType() == Material.AIR) {
            config.send(sender, "empty-hand");
            return;
        }
        Integer id = keys.getId(hand);
        ItemStack cleaned = hand.clone();
        if (!tracking.unmarkItem(cleaned)) {
            config.send(sender, "not-tracked");
            return;
        }
        if (id != null) {
            tracking.removeTracked(id);
        }
        player.getInventory().setItemInMainHand(cleaned);
        config.send(sender, "unmarked");
    }

    private void doReload(CommandSender sender) {
        if (!sender.hasPermission(ADMIN_PERM)) {
            config.send(sender, "no-permission");
            return;
        }
        String error = config.reloadWithError();
        if (error != null) {
            config.send(sender, "reload-failed", "{error}", error);
            return;
        }
        gui.closeOpenMenus();
        gui.startRefreshTask();
        tracking.startScanTask(); // pick up a possibly-changed scan interval
        config.send(sender, "reloaded");
    }

    private void doRemove(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ADMIN_PERM)) {
            config.send(sender, "no-permission");
            return;
        }
        if (args.length != 3) {
            config.send(sender, "remove-usage");
            return;
        }

        String number = args[2].startsWith("#") ? args[2].substring(1) : args[2];
        if (!number.matches("[0-9]+")) {
            config.send(sender, "remove-invalid-id");
            return;
        }
        int id;
        try {
            id = Integer.parseInt(number);
        } catch (NumberFormatException ex) {
            config.send(sender, "remove-invalid-id");
            return;
        }

        TrackedItem record = data.get(id);
        if (record == null) {
            config.send(sender, "remove-not-found", "{id}", String.valueOf(id));
            return;
        }
        TrackedItem.Ownership owner = record.getOwnership();
        if (!args[1].equalsIgnoreCase(ownerArgument(owner))
                || tracking.removeTracked(id, owner) == null) {
            config.send(sender, "remove-owner-mismatch", "{id}", String.valueOf(id),
                    "{player}", args[1]);
            return;
        }

        String name = record.getLastName();
        if (name == null || name.isEmpty()) {
            name = "Tracked Item";
        }
        config.send(sender, owner.uuid() != null ? "removed" : "removed-unowned",
                "{id}", String.valueOf(id),
                "{name}", name,
                "{player}", ownerArgument(owner));
    }

    private void doReset(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ADMIN_PERM)) {
            config.send(sender, "no-permission");
            return;
        }
        if (args.length != 2 || !args[1].equalsIgnoreCase("confirm")) {
            config.send(sender, "reset-confirm", "{count}", String.valueOf(data.size()));
            return;
        }
        int removed = tracking.resetAll();
        config.send(sender, "reset-done", "{count}", String.valueOf(removed));
    }

    @Nullable
    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        boolean admin = sender.hasPermission(ADMIN_PERM);

        // First argument: the sub-command.
        if (args.length == 1) {
            return filter(admin ? ALL_SUBS : List.of("about"), args[0]);
        }
        if (!admin) {
            return List.of();
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("reward")) {
            if (args.length == 2) {
                return filter(List.of("save", "give", "list", "delete"), args[1]);
            }
            if (args.length == 3 && args[1].equalsIgnoreCase("give")) {
                return null; // Bukkit completes online player names.
            }
            if ((args.length == 3 && args[1].equalsIgnoreCase("delete"))
                    || (args.length == 4 && args[1].equalsIgnoreCase("give"))) {
                return filter(plugin.getRewards().names(), args[args.length - 1]);
            }
        }
        if (sub.equals("reset") && args.length == 2) {
            return filter(List.of("confirm"), args[1]);
        }
        if (sub.equals("remove")) {
            if (args.length == 2) {
                // Players who currently own at least one tracked item.
                return filter(currentOwnerNames(), args[1]);
            }
            if (args.length == 3) {
                // Tracked item ids owned by the named player.
                return filter(trackedIdsOwnedBy(args[1]), args[2]);
            }
        }
        return List.of();
    }

    private List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(p)) {
                out.add(option);
            }
        }
        return out;
    }

    // A dash can't be a Minecraft username. Use it for dropped items.
    private String ownerArgument(TrackedItem.Ownership owner) {
        return owner.uuid() != null && owner.name() != null ? owner.name() : UNOWNED;
    }

    private List<String> currentOwnerNames() {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (TrackedItem record : data.getAllSorted()) {
            names.add(ownerArgument(record.getOwnership()));
        }
        return new ArrayList<>(names);
    }

    private List<String> trackedIdsOwnedBy(String playerName) {
        List<String> ids = new ArrayList<>();
        for (TrackedItem record : data.getAllSorted()) {
            if (playerName.equalsIgnoreCase(ownerArgument(record.getOwnership()))) {
                ids.add(String.valueOf(record.getId()));
            }
        }
        return ids;
    }
}
