package com.trackeditems.command;

import com.trackeditems.TrackedItemsPlugin;
import com.trackeditems.config.PluginConfig;
import com.trackeditems.data.DataManager;
import com.trackeditems.data.TrackedItem;
import com.trackeditems.gui.GuiManager;
import com.trackeditems.tracking.TrackingManager;
import com.trackeditems.util.ColorUtil;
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

    private static final List<String> ALL_SUBS = List.of("mark", "unmark", "reload", "about");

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
        if (args.length == 0) {
            openGui(sender);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "mark" -> doMark(sender);
            case "unmark" -> doUnmark(sender);
            case "reload" -> doReload(sender);
            case "about" -> doAbout(sender);
            default -> config.send(sender, "unknown-command");
        }
        return true;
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
        if (!keys.isManaged(hand)) {
            config.send(sender, "not-tracked");
            return;
        }

        ItemMeta meta = hand.getItemMeta();
        if (meta == null) {
            config.send(sender, "not-tracked");
            return;
        }

        // If this was a numbered tracked item, restore its original display name.
        Integer id = keys.getId(hand);
        keys.clearAll(meta);
        if (id != null) {
            restoreOriginalName(meta, id);
        }
        hand.setItemMeta(meta);
        player.getInventory().setItemInMainHand(hand);

        config.send(sender, "unmarked");
    }

    private void restoreOriginalName(ItemMeta meta, int id) {
        TrackedItem record = data.get(id);
        ItemStack snapshot = record == null ? null : record.toSnapshotItem();
        if (snapshot != null) {
            ItemMeta snapMeta = snapshot.getItemMeta();
            if (snapMeta != null && snapMeta.hasDisplayName()) {
                meta.displayName(snapMeta.displayName());
                return;
            }
        }
        // No stored custom name -> reset to the vanilla default name.
        meta.displayName(null);
    }

    private void doReload(CommandSender sender) {
        if (!sender.hasPermission(ADMIN_PERM)) {
            config.send(sender, "no-permission");
            return;
        }
        if (!config.reload()) {
            config.send(sender, "reload-failed");
            return;
        }
        gui.closeOpenMenus();
        tracking.startScanTask(); // pick up a possibly-changed scan interval
        config.send(sender, "reloaded");
    }

    private void doAbout(CommandSender sender) {
        var meta = plugin.getPluginMeta();
        String authors = meta.getAuthors().isEmpty() ? "Unknown" : String.join(", ", meta.getAuthors());

        sender.sendMessage(ColorUtil.legacy("&6&l" + meta.getName() + " &7v" + meta.getVersion()));
        sender.sendMessage(ColorUtil.legacy("&7Author: &e" + authors));
        sender.sendMessage(ColorUtil.legacy("&7A tracked item catalog system."));
        sender.sendMessage(ColorUtil.legacy("&7Commands:"));
        sender.sendMessage(ColorUtil.legacy("  &e/ti &7- Open the tracked items catalog"));
        sender.sendMessage(ColorUtil.legacy("  &e/ti mark &7- Mark the held item as a template &8(admin)"));
        sender.sendMessage(ColorUtil.legacy("  &e/ti unmark &7- Remove tracked data from the held item &8(admin)"));
        sender.sendMessage(ColorUtil.legacy("  &e/ti reload &7- Reload config files &8(admin)"));
        sender.sendMessage(ColorUtil.legacy("  &e/ti about &7- Show this info"));
    }

    @Nullable
    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        boolean admin = sender.hasPermission(ADMIN_PERM);
        List<String> options = admin ? ALL_SUBS : List.of("about");

        String prefix = args[0].toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String sub : options) {
            if (sub.startsWith(prefix)) {
                out.add(sub);
            }
        }
        return out;
    }
}
