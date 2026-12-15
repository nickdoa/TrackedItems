package com.trackeditems.platform;

import com.trackeditems.util.ColorUtil;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;
import java.util.function.Consumer;

/** Spigot text support. Paper overrides the operations that can preserve native components. */
public class ItemPresentation {
    public String name(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            return meta.getDisplayName();
        }
        if (meta != null && meta.hasItemName()) {
            return meta.getItemName();
        }
        return title(item.getType().name());
    }

    private String title(String key) {
        StringJoiner result = new StringJoiner(" ");
        for (String word : key.toLowerCase(Locale.ROOT).split("_")) {
            if (!word.isEmpty()) {
                result.add(Character.toUpperCase(word.charAt(0)) + word.substring(1));
            }
        }
        return result.toString();
    }

    public void prefix(ItemStack item, ItemMeta meta, String prefix) {
        meta.setDisplayName(ColorUtil.legacy(prefix + "&r") + name(item));
    }

    public void restore(ItemMeta meta, int id, @Nullable ItemStack snapshot) {
        if (snapshot != null) {
            ItemMeta original = snapshot.getItemMeta();
            meta.setDisplayName(original != null && original.hasDisplayName() ? original.getDisplayName() : null);
        } else if (meta.hasDisplayName()) {
            // A retired copy can come back from storage after its snapshot is gone.
            String name = meta.getDisplayName();
            String prefix = "[#" + id + "] ";
            int offset = 0;
            for (int i = 0; i < prefix.length(); i++) {
                // Gradients may put an RGB sequence and formatting before every character.
                while (offset + 1 < name.length() && name.charAt(offset) == '§') {
                    offset += 2;
                }
                if (offset >= name.length() || name.charAt(offset++) != prefix.charAt(i)) {
                    return;
                }
            }
            meta.setDisplayName(name.substring(name.startsWith("§r", offset) ? offset + 2 : offset));
        }
    }

    public void displayName(ItemMeta meta, String name) {
        meta.setDisplayName(ColorUtil.legacy(name));
    }

    public void appendLore(ItemMeta meta, List<String> lines) {
        if (lines.isEmpty()) {
            return;
        }
        List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
        lines.forEach(line -> lore.add(ColorUtil.legacy(line)));
        meta.setLore(lore);
    }

    protected record DeathLine(String before, String after) {
    }

    protected DeathLine splitDeathLine(String format, String playerName) {
        String text = format.replace("{player}", playerName);
        int index = text.indexOf("{item}");
        return index < 0 ? new DeathLine(text + " ", "")
                : new DeathLine(text.substring(0, index), text.substring(index + "{item}".length()));
    }

    /** Spigot's legacy SHOW_ITEM tag cannot represent modern item data components. */
    private BaseComponent deathLine(String format, String playerName, ItemStack item) {
        DeathLine line = splitDeathLine(format, playerName);
        String name = name(item);
        BaseComponent label = TextComponent.fromLegacy(name);
        ItemMeta meta = item.getItemMeta();
        if (meta != null && !meta.isHideTooltip()) {
            StringBuilder tip = new StringBuilder(name);
            if (!meta.hasItemFlag(ItemFlag.HIDE_ENCHANTS)) {
                meta.getEnchants().forEach((enchant, level) -> tip.append("\n§7")
                        .append(title(enchant.getKey().getKey())).append(' ').append(level));
            }
            if (meta.hasLore()) {
                meta.getLore().forEach(lore -> tip.append("\n§r").append(lore));
            }
            label.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacy(tip.toString()))));
        }
        return new TextComponent(TextComponent.fromLegacy(ColorUtil.legacy(line.before())),
                label, TextComponent.fromLegacy(ColorUtil.legacy(line.after())));
    }

    public Consumer<CommandSender> death(String format, String playerName, ItemStack item) {
        BaseComponent message = deathLine(format, playerName, item);
        return recipient -> {
            recipient.sendMessage("");
            recipient.spigot().sendMessage(message);
            recipient.sendMessage("");
        };
    }

    public void broadcastDeath(String format, String playerName, ItemStack item) {
        Consumer<CommandSender> message = death(format, playerName, item);
        Bukkit.getOnlinePlayers().forEach(message);
        message.accept(Bukkit.getConsoleSender());
    }
}
